package com.whileytrue.hivecraft.world;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.Logger;

/**
 * The world's link to the HiveCraft app. A game runs only while the app is running and paired with this
 * world (WorldStart freezes it otherwise).
 *
 * A world with teams also tells it what each has ("holdings": TeamReport.holdings, its hive and team chest),
 * what each online player has done and where they stand ("stats": PlayerStats), what has happened
 * ("events": GameEvents) and every kill a player has made ("kills": GameRecord).
 * Every heartbeat tells the app the world's time and counters ("clock": Countdowns.clock).
 * With FTB Chunks, it tells the app which chunks each team has claimed and keeps loaded ("claims":
 * compat/AppClaims.report), when they have changed and once a minute.
 * A world with teams tells the app who is on which with every heartbeat ("teams": Teams.roster). The app's
 * answer hands over the changes to the teams asked for in it ("orders"), which AppOrders carries out, and
 * the next heartbeats say how each went ("results") until one of them is answered. An order is taken once,
 * however often the app hands it over.
 *
 * The host has the app make a pairing key on its Set up game page, where it is shown once, and types it into the
 * game: on the Host Game screen, or with /hivecraft pair. Every five seconds the world sends the app a heartbeat,
 * POST /api/game/heartbeat, with that key and the world's own id. The first world to send one is the world
 * the app is paired with; any other is refused until the host has the app make a new key, which lets go of
 * the world.
 *
 * The link is up while the heartbeat is answered 200. A refusal (the wrong key, or an app paired with
 * another world) takes it down at once. No answer, or an app that is unwell, takes it down on the second
 * miss in a row, so one slow answer does not freeze the game. A link not heard from yet is down, and so is
 * one with no key or no address: there is no way to run a game without the app.
 *
 * Each heartbeat also carries the stamp of the setup the world runs (HiveWorldData.setupStamp), as the app
 * gave it with that setup. When the host has submitted another setup in the app since, the app's answer
 * says so ("setup_current": false) and the link is down, SETUP_CHANGED, until the world is restarted:
 * a world takes the app's setup each time it starts (SetupSync). Where the host has it on in the app, the
 * answer also says the world is to restart by itself ("restart": SetupRestart). And it says whether the
 * host has frozen the game from the app ("frozen"), which holds it like anything else does until the host
 * unfreezes it.
 *
 * The answer names, too, the players whose View Location window is open in the app ("watching"). While it
 * names anyone, WorldStart has the world say where those players are ten times a second (tellPlaces, POST
 * /api/game/locations: Whereabouts), and each answer there names who is still watched; an answer that names
 * nobody, or none, ends it until a heartbeat's answer names someone again.
 *
 * Since mod 2.74.0 the answer also says where players died and whom each death is shown to ("deaths") and
 * which waystones each player has hidden ("waystones_hidden"), and a game with the Waystones mod tells the
 * app the world's waystones ("waystones": compat/WaystoneReport), when they have changed and once a minute.
 * And it lists the waypoints players have set on the app's Map page ("waypoints"), which AppWaypoints
 * passes on to each player's own game.
 *
 * And it counts the times the host has opened the app's record of the game early ("record_views"), which
 * GameRecord tells the players of in chat.
 *
 * The Host Game screen asks once, before there is a world, whether an address and a key are right (ask())
 * and for the setup the host saved in the app (setup()): a world is created from that setup and no other.
 */
public final class AppLink {
    /** How the link stands. Only UP lets the game run. */
    public enum State {
        UP,
        /** The world has no pairing key. */
        UNPAIRED,
        /** The address is not one an app can be asked at. */
        INVALID,
        /** Nothing answers at the address. */
        SILENT,
        /** Something answers, but not a well app: its database may be down. */
        UNHEALTHY,
        /** The app does not take this world's key: it is mistyped, or the app has made a new one since. */
        WRONG_KEY,
        /** The app takes the key but is paired with another world. */
        OTHER_WORLD,
        /** The setup was changed in the app since this world last started: it takes the new one when it is restarted. */
        SETUP_CHANGED
    }

    /** What an app said when the Host Game screen asked it once. */
    public enum Answer {
        /** It is well, takes the key, and is paired with no world: a new world can be created on it. */
        READY,
        /** It is well and takes the key, but is paired with a world already: a new one would be refused. */
        PAIRED,
        /** It is well, and no key was typed to try. */
        NO_KEY,
        WRONG_KEY,
        UNHEALTHY,
        SILENT,
        INVALID
    }

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Duration PATIENCE = Duration.ofSeconds(3);
    private static final int CLAIMS_EVERY = 12; // heartbeats between sendings of claims that have not changed: a minute
    private static final int MISSES_ALLOWED = 1;
    private static HttpClient client;

    private final URI heartbeat; // null = the address is not one
    private final String key;
    private final JsonObject beat; // what every heartbeat says of the world
    private volatile JsonArray teams; // the game's teams, as each heartbeat says them; null = it has none
    private volatile JsonArray holdings; // each team's hive and team chest (TeamReport.holdings), as each heartbeat says them
    private volatile JsonArray stats; // what each online player has done (PlayerStats), as each heartbeat says it
    private volatile JsonArray claims; // each team's claimed chunks (compat/AppClaims.report), as last looked at; null = this game keeps none
    private volatile JsonArray claimsTaken; // the claims the app has: those of the last heartbeat that carried any and was answered
    private volatile int sinceClaims; // heartbeats since one carried the claims
    private volatile JsonObject clock; // the world's time and counters (Countdowns.clock), as each heartbeat says them
    private final List<JsonObject> results = new ArrayList<>(); // how orders went, each said until a heartbeat with it is answered
    private final Queue<JsonObject> orders = new ConcurrentLinkedQueue<>(); // handed over by the app and not yet carried out
    private final Set<Long> taken = ConcurrentHashMap.newKeySet(); // the ids of every order handed over: each is carried out once
    private final AtomicInteger missed = new AtomicInteger();
    private volatile State state;
    private volatile java.util.Set<String> spectators = java.util.Set.of(); // who said in the app that they will watch
    private volatile java.util.Set<String> watching = java.util.Set.of(); // whose View Location window is open in the app
    private final java.util.Set<String> mapPulls = java.util.concurrent.ConcurrentHashMap.newKeySet(); // whose maps the app's Map page asked for, until the game has asked them
    private final java.util.concurrent.atomic.AtomicBoolean placing = new java.util.concurrent.atomic.AtomicBoolean(); // whether a tellPlaces is on its way
    private volatile JsonArray deaths = new JsonArray(); // where players died and whom each is shown to, as the app's last accepted answer listed them (AppWaypoints)
    private volatile JsonObject waystonesHidden = new JsonObject(); // the waystones each player has hidden in the app, by name in lower case
    private volatile JsonArray waystones; // the world's waystones (compat/WaystoneReport), as last looked at; null = this game knows none
    private volatile JsonArray waystonesTaken; // those the app has
    private volatile int sinceWaystones; // heartbeats since one carried them
    private volatile JsonArray waypoints; // the waypoints set in the app, as its last accepted answer listed them; null = it listed none (AppWaypoints)
    private volatile int recordViews; // how often the host has opened the app's record of the game early (GameRecord.warn)
    private volatile boolean frozen; // whether the host has the game frozen from the app (WorldStart holds it)
    private volatile boolean restart; // whether the app says the world is to restart by itself for a changed setup (SetupRestart)

    /** @param address where the app answers, as the host typed it: http:// is assumed where no scheme is given */
    AppLink(String address, String key, String worldId, String worldName) {
        this(address, key, worldId, worldName, "");
    }

    /** @param setupStamp the stamp of the setup the world runs; blank = it keeps none, and the app checks nothing */
    AppLink(String address, String key, String worldId, String worldName, String setupStamp) {
        URI at = null;
        try {
            at = at(address, "/api/game/heartbeat");
        } catch (IllegalArgumentException e) {
            LOGGER.warn("HiveCraft: \"{}\" is not an address the app can be asked at", address);
        }
        this.heartbeat = at;
        this.key = key.trim();
        this.beat = new JsonObject();
        this.beat.addProperty("world_id", worldId);
        this.beat.addProperty("world_name", worldName);
        if (!setupStamp.isBlank()) this.beat.addProperty("setup_stamp", setupStamp);
        this.state = at == null ? State.INVALID : this.key.isEmpty() ? State.UNPAIRED : State.SILENT;
    }

    /** A place on the app at this address. http:// is assumed where no scheme is given.
     *  @throws IllegalArgumentException when it is not an address */
    private static URI at(String address, String path) {
        String base = address.trim().replaceAll("/+$", "");
        if (!base.contains("://")) base = "http://" + base;
        URI place = URI.create(base + path);
        if (place.getHost() == null || !"http".equals(place.getScheme()) && !"https".equals(place.getScheme())) {
            throw new IllegalArgumentException("not an http address");
        }
        return place;
    }

    /** A page of the app at this address, for the host's browser; null when it is not an address. */
    public static URI page(String address, String path) {
        try {
            return at(address, path);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static HttpClient client() {
        // HTTP/1.1 and nothing else: left to itself the client offers an upgrade to HTTP/2 with each request, and
        // the app's server, which has no HTTP/2, then does not read the heartbeat's body and refuses it (422 or 400). Seen with a real server, 2.18.0
        if (client == null) client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(PATIENCE).build();
        return client;
    }

    State state() {
        return this.state;
    }

    boolean up() {
        return this.state == State.UP;
    }

    /** The game's teams and their players (Teams.roster), which every heartbeat from now on carries. */
    void tell(JsonArray teams) {
        this.teams = teams;
    }

    /** Each team's hive and team chest (TeamReport.holdings), which the next heartbeats carry. */
    void tellHoldings(JsonArray holdings) {
        this.holdings = holdings;
    }

    /** Each team's claimed chunks (compat/AppClaims.report): carried by the next heartbeat if they have changed, and by one a minute. */
    void tellClaims(JsonArray claims) {
        this.claims = claims;
    }

    /** The world's waystones (compat/WaystoneReport): carried by the next heartbeat if they have changed, and by one a minute, as the claims are. */
    void tellWaystones(JsonArray waystones) {
        this.waystones = waystones;
    }

    /** Whether a heartbeat is to carry the claims: the app has not these, or has heard none for this many heartbeats. */
    public static boolean claimsDue(JsonArray claims, JsonArray taken, int since) {
        return claims != null && (!claims.equals(taken) || since >= CLAIMS_EVERY);
    }

    /** What each online player has done (PlayerStats.of), which the next heartbeats carry. */
    void tellStats(JsonArray stats) {
        this.stats = stats;
    }

    /** The world's time and counters (Countdowns.clock), which the next heartbeats carry. */
    void tell(JsonObject clock) {
        this.clock = clock;
    }

    /** The next order the app has handed over (AppOrders), or null: there is none waiting. */
    JsonObject order() {
        return this.orders.poll();
    }

    /** How an order went ("id", "ok", "message"): said with every heartbeat from now until one of them is answered. */
    void report(JsonObject result) {
        synchronized (this.results) {
            this.results.add(result);
        }
    }

    /** The orders in an accepted heartbeat's answer ("orders"); none in an answer without them, or one that cannot be read. */
    public static List<JsonObject> orders(String answer) {
        List<JsonObject> found = new ArrayList<>();
        try {
            JsonObject said = JsonParser.parseString(answer).getAsJsonObject();
            if (said.has("orders") && said.get("orders").isJsonArray()) {
                said.getAsJsonArray("orders").forEach(order -> {
                    if (order.isJsonObject() && order.getAsJsonObject().has("id")) found.add(order.getAsJsonObject());
                });
            }
        } catch (RuntimeException e) {
            found.clear();
        }
        return found;
    }

    /** Sends a heartbeat. The answer comes in on a thread of its own; nothing waits for it. */
    void check() {
        if (this.heartbeat == null || this.key.isEmpty()) return;
        JsonObject told = this.beat.deepCopy();
        JsonArray teams = this.teams;
        if (teams != null) told.add("teams", teams);
        JsonArray holdings = this.holdings;
        if (holdings != null) told.add("holdings", holdings);
        JsonObject clock = this.clock;
        if (clock != null) told.add("clock", clock);
        JsonArray claims = this.claims;
        boolean claimed = claimsDue(claims, this.claimsTaken, ++this.sinceClaims);
        if (claimed) told.add("claims", claims);
        JsonArray waystones = this.waystones;
        boolean stones = claimsDue(waystones, this.waystonesTaken, ++this.sinceWaystones);
        if (stones) told.add("waystones", waystones);
        JsonArray stats = this.stats;
        if (stats != null) told.add("stats", stats);
        List<JsonObject> noted = GameEvents.waiting(); // what has happened that the app has not taken yet
        if (!noted.isEmpty()) {
            JsonArray events = new JsonArray();
            noted.forEach(events::add);
            told.add("events", events);
        }
        List<JsonObject> killed = GameRecord.waiting(); // the kills the app has not taken yet
        if (!killed.isEmpty()) {
            JsonArray kills = new JsonArray();
            killed.forEach(kills::add);
            told.add("kills", kills);
        }
        List<JsonObject> happened = GameRecord.moments(); // deaths in detail, near misses and firsts the app has not taken yet
        if (!happened.isEmpty()) {
            JsonArray moments = new JsonArray();
            happened.forEach(moments::add);
            told.add("moments", moments);
        }
        List<JsonObject> said;
        synchronized (this.results) {
            said = List.copyOf(this.results);
        }
        if (!said.isEmpty()) {
            JsonArray results = new JsonArray();
            said.forEach(results::add);
            told.add("results", results);
        }
        HttpRequest request = HttpRequest.newBuilder(this.heartbeat).timeout(PATIENCE)
                .header("Authorization", "Bearer " + this.key).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(told.toString())).build();
        client().sendAsync(request, HttpResponse.BodyHandlers.ofString()).whenComplete((response, problem) -> {
            int status = problem != null ? 0 : response.statusCode();
            if (status == 200) {
                this.missed.set(0);
                synchronized (this.results) {
                    this.results.removeAll(said); // the app has them
                }
                GameEvents.taken(noted);
                GameRecord.taken(killed);
                GameRecord.momentsTaken(happened);
                this.recordViews = GameRecord.views(response.body());
                if (claimed) {
                    this.claimsTaken = claims;
                    this.sinceClaims = 0;
                }
                if (stones) {
                    this.waystonesTaken = waystones;
                    this.sinceWaystones = 0;
                }
                this.deaths = deaths(response.body());
                this.waystonesHidden = waystonesHidden(response.body());
                for (JsonObject order : orders(response.body())) {
                    if (this.taken.add(order.get("id").getAsLong())) this.orders.add(order);
                }
                this.spectators = spectators(response.body());
                this.watching = watching(response.body());
                this.mapPulls.addAll(mapPulls(response.body()));
                this.waypoints = waypoints(response.body());
                this.restart = restart(response.body());
                this.frozen = frozen(response.body());
                this.become(setupCurrent(response.body()) ? State.UP : State.SETUP_CHANGED);
            } else if (status == 401) {
                this.become(State.WRONG_KEY);
            } else if (status == 409) {
                this.become(State.OTHER_WORLD);
            } else if (this.missed.incrementAndGet() > MISSES_ALLOWED || this.state != State.UP) {
                this.become(status == 0 ? State.SILENT : State.UNHEALTHY);
            }
        });
    }

    /** The players who said in the app that they will watch, by name in lower case, as the last accepted heartbeat's answer had them. */
    java.util.Set<String> spectators() {
        return this.spectators;
    }

    /** The names in an accepted heartbeat's answer ("spectators"), in lower case; none in an answer without them, or one that cannot be read. */
    public static java.util.Set<String> spectators(String answer) {
        return names(answer, "spectators");
    }

    /** The waypoints set on the app's Map page, as its last accepted answer listed them; null where it listed none. */
    JsonArray waypoints() {
        return this.waypoints;
    }

    /** Where players died and whom each is shown to, as the app's last accepted answer listed them. */
    JsonArray deaths() {
        return this.deaths;
    }

    /** The waystones each player has hidden in the app, by the player's name in lower case. */
    JsonObject waystonesHidden() {
        return this.waystonesHidden;
    }

    /** The list in an accepted heartbeat's answer ("deaths"); empty in an answer without one (an app from
     *  before it gave any), or one that cannot be read. */
    public static JsonArray deaths(String answer) {
        try {
            JsonObject said = JsonParser.parseString(answer).getAsJsonObject();
            return said.has("deaths") && said.get("deaths").isJsonArray() ? said.getAsJsonArray("deaths") : new JsonArray();
        } catch (RuntimeException e) {
            return new JsonArray();
        }
    }

    /** What an accepted heartbeat's answer says each player has hidden of the waystones ("waystones_hidden");
     *  nothing in an answer without it, or one that cannot be read. */
    public static JsonObject waystonesHidden(String answer) {
        try {
            JsonObject said = JsonParser.parseString(answer).getAsJsonObject();
            return said.has("waystones_hidden") && said.get("waystones_hidden").isJsonObject() ? said.getAsJsonObject("waystones_hidden") : new JsonObject();
        } catch (RuntimeException e) {
            return new JsonObject();
        }
    }

    /** The list in an accepted heartbeat's answer ("waypoints"); null in an answer without one (an app from
     *  before it gave any), or one that cannot be read. */
    public static JsonArray waypoints(String answer) {
        try {
            JsonObject said = JsonParser.parseString(answer).getAsJsonObject();
            return said.has("waypoints") && said.get("waypoints").isJsonArray() ? said.getAsJsonArray("waypoints") : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** The players whose View Location window is open in the app, by name in lower case, as the app's last answer had them. */
    java.util.Set<String> watching() {
        return this.watching;
    }

    /** The names in an answer's "watching", in lower case; none in an answer without them, or one that cannot be read. */
    public static java.util.Set<String> watching(String answer) {
        return names(answer, "watching");
    }

    /** The players whose maps the app's Map page asked for since this was last called, by name in lower
     *  case: the app names them in one answer, so they are handed on once (MapPull.askNamed). */
    java.util.Set<String> takeMapPulls() {
        java.util.Set<String> taken = new java.util.HashSet<>();
        this.mapPulls.removeIf(taken::add);
        return taken;
    }

    /** The names in an accepted heartbeat's answer ("map_pull"), in lower case; none in an answer without them (an app from before it named any), or one that cannot be read. */
    public static java.util.Set<String> mapPulls(String answer) {
        return names(answer, "map_pull");
    }

    /** Tells the app where the watched players are (Whereabouts.of; POST /api/game/locations). Its answer
     *  names who is watched now. One is sent at a time: while the last is unanswered this does nothing.
     *  An answer that is not 200, or none, leaves nobody watched until the next heartbeat's answer. */
    void tellPlaces(JsonArray players) {
        if (this.heartbeat == null || this.key.isEmpty() || !this.placing.compareAndSet(false, true)) return;
        JsonObject told = new JsonObject();
        told.add("world_id", this.beat.get("world_id"));
        told.add("players", players);
        HttpRequest request = HttpRequest.newBuilder(URI.create(this.heartbeat.toString().replace("/api/game/heartbeat", "/api/game/locations"))).timeout(PATIENCE)
                .header("Authorization", "Bearer " + this.key).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(told.toString())).build();
        client().sendAsync(request, HttpResponse.BodyHandlers.ofString()).whenComplete((response, problem) -> {
            this.watching = problem == null && response.statusCode() == 200 ? watching(response.body()) : java.util.Set.of();
            this.placing.set(false);
        });
    }

    private static java.util.Set<String> names(String answer, String list) {
        java.util.Set<String> names = new java.util.HashSet<>();
        try {
            JsonObject said = JsonParser.parseString(answer).getAsJsonObject();
            if (said.has(list) && said.get(list).isJsonArray()) {
                said.getAsJsonArray(list).forEach(name -> names.add(name.getAsString().toLowerCase(java.util.Locale.ROOT)));
            }
        } catch (RuntimeException e) {
            // nobody, then
        }
        return java.util.Set.copyOf(names);
    }

    /** Hands the app something at a place of its own with the world's key (PUT): a tile of a player's map.
     *  Nothing waits for the answer; one that is refused is only written to the log. */
    /** As put, and what the app answered is handed on: its words where it took what was sent, or null. */
    void put(String path, byte[] body, String type, java.util.function.Consumer<String> answer) {
        if (this.heartbeat == null || this.key.isEmpty()) {
            answer.accept(null);
            return;
        }
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(this.heartbeat.toString().replace("/api/game/heartbeat", path))).timeout(Duration.ofSeconds(15))
                    .header("Authorization", "Bearer " + this.key).header("Content-Type", type)
                    .PUT(HttpRequest.BodyPublishers.ofByteArray(body)).build();
            client().sendAsync(request, HttpResponse.BodyHandlers.ofString()).whenComplete((response, problem) -> {
                boolean taken = problem == null && response.statusCode() == 200;
                if (!taken) LOGGER.warn("HiveCraft: the app did not take {}: {}", path.split("\\?")[0], problem != null ? "no answer" : response.statusCode());
                answer.accept(taken ? response.body() : null);
            });
        } catch (IllegalArgumentException e) {
            LOGGER.warn("HiveCraft: {} is no place on the app", path.split("\\?")[0]);
            answer.accept(null);
        }
    }

    void put(String path, byte[] body, String type) {
        if (this.heartbeat == null || this.key.isEmpty()) return;
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(this.heartbeat.toString().replace("/api/game/heartbeat", path))).timeout(Duration.ofSeconds(15))
                    .header("Authorization", "Bearer " + this.key).header("Content-Type", type)
                    .PUT(HttpRequest.BodyPublishers.ofByteArray(body)).build();
            client().sendAsync(request, HttpResponse.BodyHandlers.discarding()).whenComplete((response, problem) -> {
                if (problem != null || response.statusCode() != 200) LOGGER.warn("HiveCraft: the app did not take {}: {}", path, problem != null ? "no answer" : response.statusCode());
            });
        } catch (IllegalArgumentException e) {
            LOGGER.warn("HiveCraft: {} is no place on the app", path);
        }
    }

    /** How often the host has opened the app's record of the game early, as its last accepted answer said. */
    int recordViews() {
        return this.recordViews;
    }

    /** Whether the host has the game frozen from the app, as its last accepted answer said. */
    boolean frozen() {
        return this.frozen;
    }

    /** Whether an accepted heartbeat's answer says the host has the game frozen ("frozen"). An app from
     *  before it said either way, or an answer that cannot be read, is no. */
    public static boolean frozen(String answer) {
        try {
            JsonObject said = JsonParser.parseString(answer).getAsJsonObject();
            return said.has("frozen") && said.get("frozen").getAsBoolean();
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Whether the app's last accepted answer said the world is to restart by itself to take a changed setup. */
    boolean restart() {
        return this.state == State.SETUP_CHANGED && this.restart;
    }

    /** Whether an accepted heartbeat's answer says the world is to restart by itself ("restart"): the host has
     *  that on in the app. An app from before it said either way, or an answer that cannot be read, is no. */
    public static boolean restart(String answer) {
        try {
            JsonObject said = JsonParser.parseString(answer).getAsJsonObject();
            return said.has("restart") && said.get("restart").getAsBoolean();
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Whether an accepted heartbeat's answer says the world runs the setup submitted in the app. An app from
     *  before it said either way, or an answer that cannot be read, is taken as yes. */
    public static boolean setupCurrent(String answer) {
        try {
            JsonObject said = JsonParser.parseString(answer).getAsJsonObject();
            return !said.has("setup_current") || said.get("setup_current").getAsBoolean();
        } catch (RuntimeException e) {
            return true;
        }
    }

    private void become(State next) {
        if (this.state == next) return;
        this.state = next;
        LOGGER.info("HiveCraft: the app at {} is {}", this.heartbeat.getAuthority(), switch (next) {
            case UP -> "paired with this world";
            case SILENT -> "not answering";
            case UNHEALTHY -> "answering, but not well: is its database up?";
            case WRONG_KEY -> "refusing this world's pairing key: make a new one on the app's Set up game page, then /hivecraft pair <key>";
            case OTHER_WORLD -> "paired with another world: make a new key on the app's Set up game page, then /hivecraft pair <key>";
            case SETUP_CHANGED -> "holding a setup that was changed since this world started: restart the world and it takes the new one";
            case UNPAIRED, INVALID -> next.name();
        });
    }

    /** What the app answered when asked for the setup saved in it.
     *  @param answer READY when the key was taken; else why there is nothing
     *  @param setup  the setup, as a world keeps it; null where the answer is not READY, or the host has
     *                saved none in the app
     *  @param stamp  the setup's stamp, which the heartbeat sends back; null with no setup, or from an app
     *                that gives none */
    public record Loaded(Answer answer, JsonObject setup, String stamp) {
        public Loaded(Answer answer, JsonObject setup) {
            this(answer, setup, null);
        }
    }

    /** Asks the app at an address for the setup the host saved on its Set up game page (GET
     *  /api/game/pairing/setup, with the key): the Host Game screen creates the world from it. Nothing is
     *  changed by asking. The answer comes in on a
     *  thread of its own. */
    public static CompletableFuture<Loaded> setup(String address, String key) {
        if (key.isBlank()) return CompletableFuture.completedFuture(new Loaded(Answer.NO_KEY, null));
        HttpRequest request;
        try {
            request = HttpRequest.newBuilder(at(address, "/api/game/pairing/setup")).timeout(PATIENCE).GET()
                    .header("Authorization", "Bearer " + key.trim()).build();
        } catch (IllegalArgumentException e) {
            return CompletableFuture.completedFuture(new Loaded(Answer.INVALID, null));
        }
        return client().sendAsync(request, HttpResponse.BodyHandlers.ofString()).handle((response, problem) -> {
            if (problem != null) return new Loaded(Answer.SILENT, null);
            if (response.statusCode() == 401) return new Loaded(Answer.WRONG_KEY, null);
            if (response.statusCode() != 200) return new Loaded(Answer.UNHEALTHY, null);
            try {
                JsonObject answer = JsonParser.parseString(response.body()).getAsJsonObject();
                boolean saved = answer.get("saved").getAsBoolean();
                String stamp = saved && answer.has("stamp") && answer.get("stamp").isJsonPrimitive() ? answer.get("stamp").getAsString() : null;
                return new Loaded(Answer.READY, saved ? answer.getAsJsonObject("setup") : null, stamp);
            } catch (RuntimeException e) { // something else lives at that address
                return new Loaded(Answer.UNHEALTHY, null);
            }
        });
    }

    /** Asks the app at an address once whether it is well and takes this key. Nothing is paired by asking.
     *  The answer comes in on a thread of its own. */
    public static CompletableFuture<Answer> ask(String address, String key) {
        boolean keyed = !key.isBlank();
        HttpRequest request;
        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder(at(address, keyed ? "/api/game/pairing" : "/api/health")).timeout(PATIENCE).GET();
            if (keyed) builder.header("Authorization", "Bearer " + key.trim());
            request = builder.build();
        } catch (IllegalArgumentException e) { // not an address, or a key no header can carry
            return CompletableFuture.completedFuture(Answer.INVALID);
        }
        return client().sendAsync(request, HttpResponse.BodyHandlers.ofString()).handle((response, problem) -> {
            if (problem != null) return Answer.SILENT;
            if (response.statusCode() == 401) return Answer.WRONG_KEY;
            if (response.statusCode() != 200) return Answer.UNHEALTHY;
            try {
                JsonObject answer = JsonParser.parseString(response.body()).getAsJsonObject();
                if (keyed) return answer.get("paired").getAsBoolean() ? Answer.PAIRED : Answer.READY;
                return "ok".equals(answer.get("status").getAsString()) && "ok".equals(answer.get("database").getAsString()) ? Answer.NO_KEY : Answer.UNHEALTHY;
            } catch (RuntimeException e) { // something else lives at that address
                return Answer.UNHEALTHY;
            }
        });
    }
}
