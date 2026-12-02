package com.whileytrue.hivecraft.client;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.whileytrue.hivecraft.world.HostSettings;
import com.whileytrue.hivecraft.world.Num;
import com.whileytrue.hivecraft.world.StartingResources;
import com.whileytrue.hivecraft.world.SystemSettings;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.network.chat.Component;

/**
 * Everything a host chooses on the Host Game screen that the game's own world state has no place for. It
 * belongs to one world's setup and outlives any one HostGameScreen: the team editor, the summary and the
 * game's own warning screens all come back to a rebuilt screen.
 *
 * Most of it is only recorded so far: it goes into the setup's JSON, which is kept in the world, for the
 * parts of HiveCraft that will act on it.
 */
class HostChoices {
    static final int MAX_TEAMS = 5;
    /** The most players a game can be set to take, and the most starting spectators: each on its own, so
     *  a game has room for twice this at most. Also the most players in one team. */
    static final int MOST_PEOPLE = 50;
    /** Diamond gear dropped by a monster is kept this often. Fixed: not a setting. */
    static final int RARE_DROP_PERCENT = 5;
    /** The colours a team can have, in the order new teams are given them. The first team starts red. */
    static final List<ChatFormatting> COLOURS = List.of(ChatFormatting.RED, ChatFormatting.BLUE, ChatFormatting.GREEN,
            ChatFormatting.YELLOW, ChatFormatting.LIGHT_PURPLE, ChatFormatting.AQUA, ChatFormatting.GOLD, ChatFormatting.WHITE);

    enum Commands { OFF, ONLINE, PLAYER }

    enum NewPlayers { SMALLEST, CHOOSE, HOST, RANDOM }

    enum Switching { OFF, LIMITED, ON }

    /** Where a defeated team's players go: to the Defeated team, or to one of the teams still playing. */
    enum Defeated { DEFEATED_TEAM, REASSIGN }

    /** What the Defeated team's players are: watching, or still playing with no team to win for. */
    enum DefeatedAs { SPECTATE, PLAY }

    enum DefeatedTo { VICTOR, SMALLEST, CHOOSE, HOST, RANDOM }

    enum Backups { OFF, PLAY, DAILY }

    /** When the app fetches the map: never, after so many hours of play, or after so many hours on the clock. */
    enum MapPull { OFF, PLAY, REAL }

    enum LivesDrain { TEAM_FIRST, TEAM_LAST }

    enum Spawning { TEAMS, SHARED, RANDOM }

    /** When players who have joined may move. Equal: once the world is pregenerated and every whitelisted
     *  player has been online once. Any: once the world is pregenerated. Chosen on the setup summary. */
    enum StartType { EQUAL, ANY }

    enum Tiebreak { SCORE_POPULATION, POPULATION_SCORE }

    enum Stalemate { SUDDEN_DEATH, DRAW }

    enum AfterWin { END, CONTINUE }

    /** How teams that win together are settled when allied victory is not allowed. */
    enum JointWinners { SCORE, SUDDEN_DEATH }

    /** The ways to win. More than one can be on; none on is a game with no winner. */
    enum Win { TIME, REGICIDE, DEATHMATCH, EXODUS, SCORE, WONDER, CAPTURE_THE_FLAG }

    // System. The settings the host may change once the world runs, and the ones fixed from then on, are
    // SystemSettings': a server that runs on its own needs them too. View distance, simulation distance
    // and hives are fields below, not sliders made from a Num
    static final Num KEPT_LOADED = SystemSettings.ACTIVE_CHUNKS;
    static final Num ACTIVE_CITIZENS = SystemSettings.ACTIVE_CITIZENS;
    static final Num COMPUTER_MS = SystemSettings.COMPUTER_MS;
    static final Num PREGENERATION = new Num("pregeneration_radius", 0, 2048, 128, 512, 1, true);
    static final List<Num> PERFORMANCE = List.of(KEPT_LOADED, ACTIVE_CITIZENS, PREGENERATION);
    /** Teams: land a team may call its own. Claiming costs the server nothing, so it is not on Config. */
    static final Num CLAIMED = new Num("claimed_chunks_per_team", 100, 2000, 100, 2000);
    /** Chunks a second one processor thread makes while a world is pregenerated: 16 threads made 4,225
     *  chunks in 72 to 105 seconds in the pack as it stood on 2026-12-01. A first guess for any other. */
    private static final double CHUNKS_PER_SECOND_PER_THREAD = 3;
    static final Num BLOCK_COOLDOWN = SystemSettings.BLOCK_COOLDOWN;
    static final Num ENTITY_COOLDOWN = SystemSettings.ENTITY_COOLDOWN;
    static final Num SCAN_FREE = SystemSettings.SCAN_FREE;
    static final Num SCAN_MAX = SystemSettings.SCAN_MAX;
    static final List<Num> COMPUTERS = SystemSettings.COMPUTERS;
    // what a team may have, where it costs the server (SystemSettings says which, and why those)
    static final Num TURTLES_LOADING = SystemSettings.TURTLES_LOADING;
    static final Num TEAM_COMPUTERS = SystemSettings.TEAM_COMPUTERS;
    static final Num TEAM_TURTLES = SystemSettings.TEAM_TURTLES;
    static final Num TEAM_GEO = SystemSettings.TEAM_GEO;
    static final Num TEAM_ENVIRONMENT = SystemSettings.TEAM_ENVIRONMENT;
    static final Num GEO_SCANS = SystemSettings.GEO_SCANS;
    static final Num ENVIRONMENT_SCANS = SystemSettings.ENVIRONMENT_SCANS;
    static final List<Num> TEAM_LIMITS = SystemSettings.TEAM_LIMITS;
    // Network. What a team may ask of the app: its calls, and the live connections it holds open
    static final List<Num> API = List.of(
            new Num("api_requests_per_minute_per_team", 60, 6000, 60, 600),
            new Num("api_requests_per_minute_per_computer", 10, 600, 10, 60),
            new Num("api_storage_mb_per_team", 100, 10000, 100, 1000));
    static final List<Num> WEBSOCKETS = List.of(
            new Num("websocket_connections_per_team", 1, 64, 1, 8),
            new Num("websockets_per_computer", 1, 16, 1, 4),
            new Num("websocket_messages_per_second", 1, 60, 1, 10),
            new Num("websocket_message_kb", 16, 1024, 16, 128));
    static final Num BACKUP_HOURS = new Num("backup_hours", 1, 48, 1, 1);
    /** How many daily backups there may be: the numbers that share a day out in whole hours. */
    static final List<Integer> BACKUPS_PER_DAY = List.of(1, 2, 3, 4, 6, 8, 12, 24);
    static final Num MAP_PULL = new Num("map_pull_hours", 1, 48, 1, 2);
    /** The most alliances teams can start in: named Alpha, Bravo, Charlie until the host names them. */
    static final int MAX_ALLIANCES = 3;
    static final Num DOWNTIME_HOURS = new Num("downtime_hours", 1, 12, 1, 1);

    // World
    static final Num PLAYER_LIVES = new Num("player_lives", 0, 20, 1, 0, 1, true);
    static final Num TEAM_LIVES = new Num("team_lives", 0, 100, 1, 0, 1, true);
    static final Num SPAWN_DISTANCE = new Num("team_spawn_distance", 500, 10000, 500, 2000);
    static final Num FORFEIT_DAYS = new Num("forfeit_days", 0, 30, 1, 5, 1, true);

    // HiveCraft
    static final List<Num> HIVE = List.of(
            new Num("turtle_fuel_limit", 5000, 100000, 5000, 20000),
            new Num("advanced_turtle_fuel_limit", 20000, 500000, 20000, 100000),
            new Num("computer_disk_kb", 100, 2000, 100, 500),
            new Num("advanced_computer_disk_kb", 100, 4000, 100, 1000));
    static final List<Num> THREAT = List.of(
            new Num("colonies_for_difficulty", 1, MAX_TEAMS, 1, 1),
            new Num("mob_difficulty_cap", 0, 250, 10, 80),
            new Num("difficulty_per_day", 0, 20, 1, 5, 10, false),
            new Num("raid_difficulty", 5, 30, 1, 15, 10, false));

    static class Team {
        String name;
        ChatFormatting colour;
        String leader = ""; // a player's name, or blank: chosen at random
        String reserved = ""; // player names, separated by commas
        Path flag; // a PNG picture on this computer, or none
        Path anthem; // an OGG sound file on this computer, or none
        int alliance; // the alliance the team starts in, 1 to MAX_ALLIANCES, or 0: none
        boolean hive = true; // whether the team may have a hive. One without is in the game for flavour

        Team(ChatFormatting colour) {
            this.colour = colour;
            this.name = Component.translatable("hivecraft.team.default", colourName(colour)).getString();
        }

        /** The Defeated team: no colour to choose, no leader, no places, and never a hive. */
        Team() {
            this.colour = ChatFormatting.DARK_GRAY;
            this.name = Component.translatable("hivecraft.team.defeated.name").getString();
            this.hive = false;
        }
    }

    // System
    SystemTest system = SystemTest.run();
    int viewDistance = this.system.viewDistance();
    int simulationDistance = this.system.simulationDistance();
    int hives = this.system.hives();
    Backups backups = Backups.PLAY;
    MapPull mapPull = MapPull.PLAY;
    int backupAt = 8; // the first daily backup, in half hours past midnight: 04:00
    int backupsPerDay = 1; // one of BACKUPS_PER_DAY: the rest follow the first, evenly apart
    boolean downtime = false;
    int downtimeAt = 8;

    boolean chunkTurtles = true;

    // Teams. There are always MAX_TEAMS of them, team 1 to team 5, each in a colour of its own to begin
    // with; the first teamCount are in the game, and the rest keep what was set on them
    final List<Team> teams = new ArrayList<>();
    /** The sixth team, where the players of defeated teams go when {@link #defeated} says so. */
    final Team defeatedTeam = new Team();
    DefeatedAs defeatedAs = DefeatedAs.SPECTATE;
    int teamCount = 1;

    {
        for (int index = 0; index < MAX_TEAMS; index++) this.teams.add(new Team(COLOURS.get(index)));
    }

    int maxPlayers = 8;
    int maxPerTeam = 4;
    NewPlayers newPlayers = NewPlayers.SMALLEST;
    Switching switching = Switching.OFF;
    boolean alliances = false;
    /** The alliances teams can start in, by name: alliance 1 first. A blank one goes by its first name. */
    final List<String> allianceNames = new ArrayList<>();

    {
        for (int alliance = 1; alliance <= MAX_ALLIANCES; alliance++) this.allianceNames.add(allianceDefault(alliance));
    }

    static String allianceDefault(int alliance) {
        return Component.translatable("hivecraft.alliance.default." + alliance).getString();
    }

    String allianceName(int alliance) {
        String name = this.allianceNames.get(alliance - 1).trim();
        return name.isEmpty() ? allianceDefault(alliance) : name;
    }
    boolean friendlyFire = false;
    boolean whitelistOn = false;
    String whitelist = "";
    boolean spectators = false;
    int maxSpectators = 8; // people who join to watch. A player who is defeated and watches is still one of maxPlayers
    Defeated defeated = Defeated.DEFEATED_TEAM;
    DefeatedTo defeatedTo = DefeatedTo.VICTOR;

    // World
    Commands commands = Commands.ONLINE;
    int votePercent = HostSettings.DEFAULT_VOTE_PERCENT;
    boolean starvingKills = true;
    StartingResources resources = StartingResources.MINIMAL;
    int insomniaDays = HostSettings.DEFAULT_INSOMNIA_DAYS; // 0 = never
    int sleepingPercent = HostSettings.DEFAULT_SLEEPING_PERCENT;
    LivesDrain livesDrain = LivesDrain.TEAM_LAST;
    boolean buyLives = false;
    Spawning spawning = Spawning.TEAMS;
    StartType startType = StartType.EQUAL;

    // Network
    int port = HostSettings.DEFAULT_PORT; // the port other players join on
    String app = HostSettings.DEFAULT_APP; // where the HiveCraft app answers: the game runs only while it does
    /** The app's pairing key, from its home page. Never in the setup's JSON, which is shown and copied:
     *  it goes into the world on its own (HostSettings). */
    String appKey = "";

    // Win
    final Map<Win, Boolean> wins = new HashMap<>();
    int lengthDays = 100;
    Tiebreak tiebreak = Tiebreak.SCORE_POPULATION;
    Stalemate stalemate = Stalemate.SUDDEN_DEATH;
    AfterWin afterWin = AfterWin.CONTINUE;
    boolean alliedVictory = true;
    JointWinners jointWinners = JointWinners.SCORE;
    /** Win: minutes from the joint win to the sudden death that settles it. */
    static final Num SUDDEN_DEATH_GRACE = new Num("sudden_death_grace_minutes", 0, 60, 5, 10);

    // HiveCraft
    boolean capturableTurtles = true;

    /** The slider settings, by id. One not moved yet has its starting value. */
    private final Map<String, Integer> numbers = new HashMap<>();

    int page = -1; // the page being shown; -1 = not opened yet
    /** How far down each scrolling page is, so a page redrawn stays where it was. */
    final Map<Integer, Double> scrolled = new HashMap<>();

    int get(Num setting) {
        return this.numbers.getOrDefault(setting.id(), setting.start());
    }

    void set(Num setting, int value) {
        this.numbers.put(setting.id(), value);
    }

    boolean wins(Win by) {
        return this.wins.getOrDefault(by, false);
    }

    /** Whether any of the ways to win that alliances matter to is on: the ones about who is left. */
    boolean allianceWins() {
        return this.wins(Win.REGICIDE) || this.wins(Win.DEATHMATCH) || this.wins(Win.EXODUS);
    }

    /** How many places a pregeneration has to be made around: every team's own spawn zone where teams
     *  spawn apart, else the one spawn. */
    int pregenerationZones() {
        return this.spawning == Spawning.TEAMS ? this.teamCount : 1;
    }

    /** The chunks a pregeneration out to this radius makes: Chunky's square, around every spawn zone. */
    int pregenerationChunks(int radius) {
        int side = 2 * (radius / 16) + 1;
        return side * side * this.pregenerationZones();
    }

    /** About how long that takes on this computer, in words: "2 min", "1 h 10 min". An estimate from the
     *  processor's threads alone; the land, the disk and everything else running move it. */
    String pregenerationTime(int radius) {
        double seconds = this.pregenerationChunks(radius) / (CHUNKS_PER_SECOND_PER_THREAD * Math.max(4, this.system.threads()));
        long minutes = Math.max(1, Math.round(seconds / 60));
        return minutes < 60 ? minutes + " min" : minutes / 60 + " h " + minutes % 60 + " min";
    }

    /** A slider setting as it is shown: 2,500, or 1.5 where it is kept in tenths. */
    static String shown(Num setting, int value) {
        return setting.divisor() > 1 ? String.format(Locale.ROOT, "%.1f", value / (double) setting.divisor()) : String.format(Locale.ROOT, "%,d", value);
    }

    /** A time of day from half hours past midnight: 8 is 04:00. */
    static String clock(int halfHours) {
        return String.format(Locale.ROOT, "%02d:%02d", halfHours / 2, halfHours % 2 * 30);
    }

    private void write(JsonObject to, Num setting) {
        int value = this.get(setting);
        if (setting.zeroOff() && value == 0) to.addProperty(setting.id(), "off");
        else if (setting.divisor() > 1) to.addProperty(setting.id(), value / (double) setting.divisor());
        else to.addProperty(setting.id(), value);
    }

    private void write(JsonObject to, List<Num> settings) {
        settings.forEach(setting -> this.write(to, setting));
    }

    /** Where a team's flag and anthem are kept inside the world's folder. */
    static String teamFolder(int index) {
        return "hivecraft/teams/" + (index + 1);
    }

    /** Reads the computer again and puts the System settings back to what is recommended for it. */
    void retest() {
        this.system = SystemTest.run();
        this.viewDistance = this.system.viewDistance();
        this.simulationDistance = this.system.simulationDistance();
        this.hives = Math.max(this.system.hives(), Math.max(1, this.hiveTeams())); // never fewer than the teams that may have one
    }

    static boolean portInRange(int port) {
        return port >= HostSettings.LOWEST_PORT && port <= HostSettings.HIGHEST_PORT;
    }

    /** Why a world cannot be created on a port: it must be one the game can open, and free on this
     *  computer right now. Null when it can. */
    static Component portProblem(int port) {
        return !portInRange(port) ? Component.translatable("hivecraft.network.port.invalid", HostSettings.LOWEST_PORT, HostSettings.HIGHEST_PORT)
                : !net.minecraft.util.HttpUtil.isPortAvailable(port) ? Component.translatable("hivecraft.network.port.taken", port)
                : null;
    }

    /** How many of the teams in the game may have a hive: the hives the world needs room for. */
    int hiveTeams() {
        int count = 0;
        for (int index = 0; index < this.teamCount; index++) if (this.teams.get(index).hive) count++;
        return count;
    }

    /** Where the Defeated team's flag and anthem are kept inside the world's folder. */
    static final String DEFEATED_FOLDER = "hivecraft/teams/defeated";

    /** Whether a team, 0 for team 1, is in the game. */
    boolean playing(int index) {
        return index < this.teamCount;
    }

    /** How many of a full game's players a share comes to, rounded up: 51% of 3 is 2. */
    int playersFor(int percent) {
        return Math.max(1, (int) Math.ceil(this.maxPlayers * percent / 100.0));
    }

    /** Everyone the game has to have room for at once: its players, alive or defeated and watching, and
     *  the spectators who joined to watch. The two are set apart from each other. */
    int slots() {
        return this.maxPlayers + (this.spectators ? this.maxSpectators : 0);
    }

    /**
     * What these settings are predicted to cost a full game at its worst: everyone online, spectators
     * too, and far from the others. Rough sums, not measurements: a chunk that is running is taken to cost a fixed slice of a
     * tick, and a chunk in memory a fixed amount of it.
     *
     * @param tickingChunks chunks kept running: everyone's simulation distance, and every hive's
     *                      chunks kept loaded
     * @param tickPercent   how much of each tick, 50 ms long, the world and the computers are predicted
     *                      to use
     * @param memoryGb      the memory the game is predicted to need
     * @param level         0 Low, 1 Moderate, 2 High, 3 Ultra-High: the worse of the tick and the memory
     *                      against what this computer gave the game
     */
    record Impact(int tickingChunks, int tickPercent, double memoryGb, int level) {
        /** The ticks a second the game is predicted to manage: 20 while a tick fits in its 50 ms, fewer
         *  once it does not. 179% of a tick is 11 a second, a game at a little over half speed. */
        int ticksPerSecond() {
            return this.tickPercent <= 100 ? 20 : Math.max(1, Math.round(2000f / this.tickPercent));
        }
    }

    private static final double TICK_MS_PER_CHUNK = 0.004; // a running chunk's slice of a tick
    private static final double GB_PER_CHUNK = 0.00015; // 150 KB a chunk in memory

    /** 0 Low, 1 Moderate, 2 High, 3 Ultra-High, from a share of what there is: of a tick, or of the game's memory. */
    private static int level(double share) {
        return share < 0.4 ? 0 : share < 0.7 ? 1 : share < 1.0 ? 2 : 3;
    }

    private int keptLoaded() {
        return this.hives * this.get(KEPT_LOADED);
    }

    Impact impact() {
        return this.impactOf(this.slots(), this.viewDistance, this.simulationDistance, this.keptLoaded(), this.get(COMPUTER_MS));
    }

    /** The sum behind impact(), for any settings: these, or ones being weighed for a recommendation. */
    private Impact impactOf(int slots, int view, int simulation, int kept, int computerMs) {
        int side = 2 * simulation + 1;
        int ticking = slots * side * side + kept;
        int seen = 2 * view + 1;
        int inMemory = slots * seen * seen + kept;
        double tickMs = ticking * TICK_MS_PER_CHUNK + computerMs;
        double memory = 5.0 + inMemory * GB_PER_CHUNK; // the pack's own five or so
        int tickPercent = (int) Math.round(tickMs / 50.0 * 100.0);
        return new Impact(ticking, tickPercent, memory, level(Math.max(tickPercent / 100.0, memory / Math.max(1, this.system.gameGb()))));
    }

    /**
     * The performance settings recommended for a game the host described, on this computer. Null in
     * {@link #recommended} until the host has asked for one.
     *
     * @param rating  the server load aimed for: the impact the settings are to come to, 0 Low to
     *                3 Ultra-High. An aim, not a limit: the settings are the fullest that still rate it
     * @param numbers the slider settings recommended, in the order they are shown
     * @param impact  what the recommended settings are predicted to cost
     */
    record Recommended(int teams, int players, int spectators, int rating, int view, int simulation, int hives,
                       Map<Num, Integer> numbers, Impact impact) { }

    Recommended recommended;

    private static final int RECOMMEND_STEPS = 18; // from the leanest settings weighed to the fullest

    /**
     * Works the recommendation out. View distance, simulation distance, chunks kept loaded and computer
     * time have sums (impactOf): they are raised together, step by step, and the fullest step that still
     * rates as asked is taken; if even the leanest rates worse, the leanest is. The rest have no sum yet
     * and go by the rating alone: first guesses, until the stress tests (docs/v2.md) replace them.
     */
    Recommended recommend(int teams, int players, int spectators, int rating) {
        int slots = players + spectators;
        int step = RECOMMEND_STEPS;
        while (step > 0 && this.impactOf(slots, 6 + step, simulationAt(step), teams * 25 * (step + 1), 4 + step).level() > rating) step--;
        int view = 6 + step;
        int simulation = simulationAt(step);
        Map<Num, Integer> numbers = new java.util.LinkedHashMap<>();
        numbers.put(KEPT_LOADED, 25 * (step + 1));
        numbers.put(ACTIVE_CITIZENS, new int[] {100, 150, 250, 400}[rating]);
        // pregeneration is done before anyone plays and costs a running game nothing: not recommended on
        numbers.put(COMPUTER_MS, 4 + step);
        numbers.put(BLOCK_COOLDOWN, new int[] {30, 20, 10, 10}[rating]);
        numbers.put(ENTITY_COOLDOWN, new int[] {30, 20, 10, 10}[rating]);
        numbers.put(SCAN_FREE, new int[] {8, 8, 12, 16}[rating]);
        numbers.put(SCAN_MAX, new int[] {16, 24, 32, 48}[rating]);
        numbers.put(TEAM_COMPUTERS, new int[] {20, 50, 100, 150}[rating]);
        numbers.put(TEAM_TURTLES, new int[] {20, 50, 100, 150}[rating]);
        numbers.put(TEAM_GEO, new int[] {2, 8, 16, 32}[rating]);
        numbers.put(TEAM_ENVIRONMENT, new int[] {2, 8, 16, 32}[rating]);
        numbers.put(GEO_SCANS, new int[] {30, 60, 120, 240}[rating]);
        numbers.put(ENVIRONMENT_SCANS, new int[] {30, 60, 120, 240}[rating]);
        numbers.put(TURTLES_LOADING, new int[] {2, 4, 8, 16}[rating]);
        return new Recommended(teams, players, spectators, rating, view, simulation, teams, numbers,
                this.impactOf(slots, view, simulation, teams * numbers.get(KEPT_LOADED), numbers.get(COMPUTER_MS)));
    }

    private static int simulationAt(int step) {
        return 5 + (step * 2 + 1) / 3; // 5 to 17, always under the view distance of the same step
    }

    /** Sets the game up as recommended: the performance settings, and the teams, players and spectators
     *  the recommendation was made for. */
    void useRecommended() {
        Recommended to = this.recommended;
        this.viewDistance = to.view();
        this.simulationDistance = to.simulation();
        to.numbers().forEach(this::set);
        this.maxPlayers = to.players();
        this.spectators = to.spectators() > 0;
        if (this.spectators) this.maxSpectators = to.spectators();
        this.teamCount = to.teams();
        this.hives = Math.max(to.hives(), Math.max(1, this.hiveTeams()));
    }

    // What one setting alone is predicted to cost, as a level like the whole game's: its own share of a
    // tick or of the game's memory. The same rough sums as impact(). A setting with no sum yet has no
    // level (NOT_MEASURED) until the game has been measured under load.
    static final int NOT_MEASURED = -1;

    /** View distance: the chunks everyone is sent, in memory. */
    int viewImpact() {
        int seen = 2 * this.viewDistance + 1;
        return level(this.slots() * seen * seen * GB_PER_CHUNK / Math.max(1, this.system.gameGb()));
    }

    /** Simulation distance: the chunks kept running around everyone. */
    int simulationImpact() {
        int side = 2 * this.simulationDistance + 1;
        return level(this.slots() * side * side * TICK_MS_PER_CHUNK / 50.0);
    }

    /** Hives, and active chunks per team: the chunks every hive keeps running with nobody near. */
    int keptLoadedImpact() {
        return level(Math.max(this.keptLoaded() * TICK_MS_PER_CHUNK / 50.0, this.keptLoaded() * GB_PER_CHUNK / Math.max(1, this.system.gameGb())));
    }

    /** Computer time per tick: its own share of the tick. */
    int computerImpact() {
        return level(this.get(COMPUTER_MS) / 50.0);
    }

    static String colourName(ChatFormatting colour) {
        String name = colour.getName().replace('_', ' ');
        return name.substring(0, 1).toUpperCase(Locale.ROOT) + name.substring(1);
    }

    static List<String> names(String commaSeparated) {
        List<String> names = new ArrayList<>();
        for (String name : commaSeparated.split(",")) {
            if (!name.isBlank()) names.add(name.trim());
        }
        return names;
    }

    private static JsonArray array(List<String> values) {
        JsonArray array = new JsonArray();
        values.forEach(array::add);
        return array;
    }

    private static String id(Enum<?> value) {
        return value.name().toLowerCase(Locale.ROOT);
    }

    // Reading a setup back: what the app's Set up game page saved, in the JSON toJson writes

    private static JsonObject child(JsonObject from, String name) {
        return from.has(name) && from.get(name).isJsonObject() ? from.getAsJsonObject(name) : new JsonObject();
    }

    private static String text(JsonObject from, String name, String fallback) {
        return from.has(name) && from.get(name).isJsonPrimitive() ? from.get(name).getAsString() : fallback;
    }

    private static boolean flag(JsonObject from, String name, boolean fallback) {
        return from.has(name) && from.get(name).isJsonPrimitive() && from.getAsJsonPrimitive(name).isBoolean() ? from.get(name).getAsBoolean() : fallback;
    }

    /** A whole number kept within its limits; a word in its place ("never", "unlimited") is 0. */
    private static int whole(JsonObject from, String name, int low, int high, int fallback) {
        if (!from.has(name) || !from.get(name).isJsonPrimitive()) return fallback;
        return from.getAsJsonPrimitive(name).isNumber() ? Math.max(low, Math.min(high, from.get(name).getAsInt())) : 0;
    }

    private static <E extends Enum<E>> E pick(E[] values, JsonObject from, String name, E fallback) {
        String id = text(from, name, "");
        for (E value : values) if (id(value).equals(id)) return value;
        return fallback;
    }

    private static String joined(JsonObject from, String name) {
        List<String> names = new ArrayList<>();
        if (from.has(name) && from.get(name).isJsonArray()) from.getAsJsonArray(name).forEach(entry -> names.add(entry.getAsString()));
        return String.join(", ", names);
    }

    /** A time of day back to half hours past midnight: "04:00" is 8. */
    private static int halfHours(String clock, int fallback) {
        try {
            String[] parts = clock.split(":");
            return (Integer.parseInt(parts[0]) * 2 + Integer.parseInt(parts[1]) / 30) % 48;
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    private void read(JsonObject from, Num setting) {
        if (!from.has(setting.id()) || !from.get(setting.id()).isJsonPrimitive()) return;
        var value = from.getAsJsonPrimitive(setting.id());
        if (value.isNumber()) this.set(setting, setting.nearest((int) Math.round(value.getAsDouble() * setting.divisor())));
        else if (setting.zeroOff()) this.set(setting, 0); // "off"
    }

    private void read(JsonObject from, List<Num> settings) {
        settings.forEach(setting -> this.read(from, setting));
    }

    /**
     * Takes a setup as toJson writes it: the one the host saved in the app. Whatever it does not say stays
     * as it is here, and so do the app's address and key, the teams' flags and anthems, and the teams not
     * in the game. The world's name, difficulty and seed go into the game's own state.
     */
    void fromJson(JsonObject setup, WorldCreationUiState state) {
        JsonObject system = child(setup, "system");
        JsonObject limits = child(system, "team_limits");
        this.viewDistance = whole(system, "view_distance", SystemSettings.VIEW.min(), SystemSettings.VIEW.max(), this.viewDistance);
        this.simulationDistance = whole(system, "simulation_distance", SystemSettings.SIMULATION.min(), SystemSettings.SIMULATION.max(), this.simulationDistance);
        this.read(system, PERFORMANCE);
        this.read(system, COMPUTERS);
        this.read(limits, TEAM_LIMITS);
        this.chunkTurtles = flag(limits, SystemSettings.CHUNK_TURTLES, this.chunkTurtles);
        this.read(limits, TURTLES_LOADING);
        this.backups = pick(Backups.values(), system, "backups", this.backups);
        this.read(system, BACKUP_HOURS);
        int perDay = whole(system, "backups_per_day", 1, 24, this.backupsPerDay);
        if (BACKUPS_PER_DAY.contains(perDay)) this.backupsPerDay = perDay;
        if (system.has("backup_times") && system.get("backup_times").isJsonArray() && !system.getAsJsonArray("backup_times").isEmpty()) {
            this.backupAt = halfHours(system.getAsJsonArray("backup_times").get(0).getAsString(), this.backupAt);
        }
        this.mapPull = pick(MapPull.values(), system, "map_pull", this.mapPull);
        this.read(system, MAP_PULL);
        this.downtime = flag(system, "scheduled_downtime", this.downtime);
        this.downtimeAt = halfHours(text(system, "downtime_at", ""), this.downtimeAt);
        this.read(system, DOWNTIME_HOURS);

        JsonObject network = child(setup, "network");
        int port = whole(network, "port", 0, HostSettings.HIGHEST_PORT, this.port);
        if (portInRange(port)) this.port = port;
        this.read(child(network, "api"), API);
        this.read(child(network, "websockets"), WEBSOCKETS);

        JsonObject teams = child(setup, "teams");
        this.read(teams, CLAIMED);
        this.alliances = flag(teams, "alliances", this.alliances);
        if (teams.has("starting_alliances") && teams.get("starting_alliances").isJsonArray()) {
            int alliance = 0;
            for (var entry : teams.getAsJsonArray("starting_alliances")) {
                if (alliance < MAX_ALLIANCES) this.allianceNames.set(alliance++, text(entry.getAsJsonObject(), "name", allianceDefault(alliance)));
            }
        }
        if (teams.has("teams") && teams.get("teams").isJsonArray() && !teams.getAsJsonArray("teams").isEmpty()) {
            var list = teams.getAsJsonArray("teams");
            this.teamCount = Math.min(MAX_TEAMS, list.size());
            for (int index = 0; index < this.teamCount; index++) {
                JsonObject entry = list.get(index).getAsJsonObject();
                Team team = this.teams.get(index);
                team.name = text(entry, "name", team.name);
                ChatFormatting colour = ChatFormatting.getByName(text(entry, "colour", ""));
                if (colour != null && COLOURS.contains(colour)) team.colour = colour;
                String leader = text(entry, "leader", "random");
                team.leader = leader.equals("random") ? "" : leader;
                team.reserved = joined(entry, "reserved_for");
                team.hive = flag(entry, "hive", team.hive);
                team.alliance = this.allianceNames.indexOf(text(entry, "alliance", "")) + 1; // 0 where it names none
            }
        }
        this.maxPlayers = whole(teams, "max_players", 1, MOST_PEOPLE, this.maxPlayers);
        this.maxPerTeam = whole(teams, "max_players_per_team", 1, MOST_PEOPLE, this.maxPerTeam);
        this.newPlayers = pick(NewPlayers.values(), teams, "new_players", this.newPlayers);
        this.switching = pick(Switching.values(), teams, "team_switching", this.switching);
        this.friendlyFire = flag(teams, "friendly_fire", this.friendlyFire);
        this.whitelistOn = flag(teams, "whitelist", this.whitelistOn);
        if (teams.has("whitelisted")) this.whitelist = joined(teams, "whitelisted");
        this.spectators = flag(teams, "spectators", this.spectators);
        this.maxSpectators = whole(teams, "max_starting_spectators", 0, MOST_PEOPLE, this.maxSpectators);
        this.defeated = pick(Defeated.values(), teams, "defeated_players", this.defeated);
        this.defeatedTo = pick(DefeatedTo.values(), teams, "defeated_players_join", this.defeatedTo);
        JsonObject fallen = child(teams, "defeated_team");
        this.defeatedTeam.name = text(fallen, "name", this.defeatedTeam.name);
        this.defeatedAs = pick(DefeatedAs.values(), fallen, "players", this.defeatedAs);
        this.hives = Math.max(whole(system, "max_hives", 1, SystemSettings.MAX_HIVES, this.hives), Math.max(1, this.hiveTeams()));

        JsonObject world = child(setup, "world");
        String name = text(world, "world_name", "").trim();
        if (!name.isEmpty()) state.setName(name);
        net.minecraft.world.Difficulty difficulty = net.minecraft.world.Difficulty.byName(text(world, "difficulty", ""));
        if (difficulty != null && difficulty != net.minecraft.world.Difficulty.PEACEFUL) state.setDifficulty(difficulty);
        if (world.has("seed")) state.setSeed(text(world, "seed", "random").equals("random") ? "" : text(world, "seed", ""));
        this.commands = switch (text(world, "commands", "")) {
            case "off" -> Commands.OFF;
            case "online_vote" -> Commands.ONLINE;
            case "player_vote" -> Commands.PLAYER;
            default -> this.commands;
        };
        this.votePercent = whole(world, "command_vote_percent", 1, 100, this.votePercent);
        this.starvingKills = flag(world, "starving_to_death", this.starvingKills);
        if (world.has("player_starting_resources")) this.resources = StartingResources.byId(text(world, "player_starting_resources", ""));
        int insomnia = whole(world, "insomnia_days", 0, 20, this.insomniaDays); // "never" is 0
        this.insomniaDays = insomnia == 0 ? 0 : Math.max(HostSettings.VANILLA_INSOMNIA_DAYS, insomnia);
        this.sleepingPercent = whole(world, "sleeping_percentage", 1, 100, this.sleepingPercent);
        this.read(world, List.of(PLAYER_LIVES, TEAM_LIVES, SPAWN_DISTANCE, FORFEIT_DAYS));
        if (world.has("player_lives") && !world.getAsJsonPrimitive("player_lives").isNumber()) this.set(PLAYER_LIVES, 0); // "unlimited"
        if (world.has("team_lives") && !world.getAsJsonPrimitive("team_lives").isNumber()) this.set(TEAM_LIVES, 0); // "none"
        this.livesDrain = pick(LivesDrain.values(), world, "lives_drain", this.livesDrain);
        this.buyLives = flag(world, "buying_lives", this.buyLives);
        this.spawning = pick(Spawning.values(), world, "spawning", this.spawning);
        this.startType = pick(StartType.values(), world, "player_start_type", this.startType);

        JsonObject win = child(setup, "win_conditions");
        if (win.has("conditions") && win.get("conditions").isJsonArray()) {
            this.wins.clear();
            for (var way : win.getAsJsonArray("conditions")) {
                String id = way.getAsString();
                for (Win by : Win.values()) if ((by == Win.TIME ? "time_limit" : id(by)).equals(id)) this.wins.put(by, true);
            }
        }
        this.lengthDays = Math.max(5, whole(win, "length_days", 5, 200, this.lengthDays) / 5 * 5);
        if (win.has("tiebreakers") && win.get("tiebreakers").isJsonArray() && !win.getAsJsonArray("tiebreakers").isEmpty()) {
            this.tiebreak = win.getAsJsonArray("tiebreakers").get(0).getAsString().equals("population") ? Tiebreak.POPULATION_SCORE : Tiebreak.SCORE_POPULATION;
        }
        this.stalemate = pick(Stalemate.values(), win, "stalemate", this.stalemate);
        this.alliedVictory = flag(win, "allied_victory", this.alliedVictory);
        this.jointWinners = pick(JointWinners.values(), win, "joint_winners", this.jointWinners);
        this.read(win, SUDDEN_DEATH_GRACE);
        this.afterWin = pick(AfterWin.values(), win, "after_win", this.afterWin);

        JsonObject hivecraft = child(setup, "hivecraft");
        this.read(hivecraft, HIVE);
        this.capturableTurtles = flag(hivecraft, "capturable_turtles", this.capturableTurtles);
        this.read(hivecraft, THREAT);
    }

    /** The whole setup as text, the fixed parts included: what the summary shows and copies, and what is
     *  kept in the world. */
    String toJson(WorldCreationUiState state) {
        JsonObject system = new JsonObject();
        system.addProperty("view_distance", this.viewDistance);
        system.addProperty("simulation_distance", this.simulationDistance);
        system.addProperty("max_hives", this.hives);
        this.write(system, PERFORMANCE);
        this.write(system, COMPUTERS);
        JsonObject limits = new JsonObject();
        this.write(limits, TEAM_LIMITS);
        limits.addProperty(SystemSettings.CHUNK_TURTLES, this.chunkTurtles);
        if (this.chunkTurtles) this.write(limits, TURTLES_LOADING);
        system.add("team_limits", limits);
        system.addProperty("backups", id(this.backups));
        if (this.backups == Backups.PLAY) this.write(system, BACKUP_HOURS);
        if (this.backups == Backups.DAILY) {
            system.addProperty("backups_per_day", this.backupsPerDay);
            JsonArray times = new JsonArray();
            for (int backup = 0; backup < this.backupsPerDay; backup++) {
                times.add(clock((this.backupAt + backup * 48 / this.backupsPerDay) % 48));
            }
            system.add("backup_times", times);
        }
        system.addProperty("map_pull", id(this.mapPull)); // off, or by hours of play or real hours
        if (this.mapPull != MapPull.OFF) this.write(system, MAP_PULL);
        system.addProperty("scheduled_downtime", this.downtime);
        if (this.downtime) {
            system.addProperty("downtime_at", clock(this.downtimeAt));
            this.write(system, DOWNTIME_HOURS);
        }

        JsonObject network = new JsonObject();
        network.addProperty("port", this.port);
        network.addProperty("app", this.app.trim()); // as it was at setup: the world keeps its own, which the host can change
        JsonObject api = new JsonObject();
        this.write(api, API);
        network.add("api", api);
        JsonObject websockets = new JsonObject();
        this.write(websockets, WEBSOCKETS);
        network.add("websockets", websockets);

        JsonObject teams = new JsonObject();
        this.write(teams, CLAIMED);
        JsonArray list = new JsonArray();
        for (int index = 0; index < this.teamCount; index++) { // the teams in the game; the others are left out
            Team team = this.teams.get(index);
            JsonObject entry = new JsonObject();
            entry.addProperty("team", index + 1);
            entry.addProperty("name", team.name.trim());
            entry.addProperty("colour", team.colour.getName());
            entry.addProperty("leader", team.leader.isBlank() ? "random" : team.leader.trim());
            entry.add("reserved_for", array(names(team.reserved)));
            entry.addProperty("hive", team.hive);
            if (team.flag != null) entry.addProperty("flag", teamFolder(index) + "/flag.png");
            if (team.anthem != null) entry.addProperty("anthem", teamFolder(index) + "/anthem.ogg");
            if (this.alliances && team.alliance > 0) entry.addProperty("alliance", this.allianceName(team.alliance));
            list.add(entry);
        }
        teams.add("teams", list);
        teams.addProperty("max_players", this.maxPlayers);
        teams.addProperty("max_players_per_team", this.maxPerTeam);
        teams.addProperty("new_players", id(this.newPlayers));
        teams.addProperty("team_switching", id(this.switching));
        teams.addProperty("alliances", this.alliances);
        if (this.alliances) { // the alliances teams start in: the ones with a team in the game, and those teams
            JsonArray starting = new JsonArray();
            for (int alliance = 1; alliance <= MAX_ALLIANCES; alliance++) {
                JsonArray members = new JsonArray();
                for (int index = 0; index < this.teamCount; index++) {
                    if (this.teams.get(index).alliance == alliance) members.add(index + 1);
                }
                if (members.isEmpty()) continue;
                JsonObject entry = new JsonObject();
                entry.addProperty("name", this.allianceName(alliance));
                entry.add("teams", members);
                starting.add(entry);
            }
            teams.add("starting_alliances", starting);
        }
        teams.addProperty("friendly_fire", this.friendlyFire);
        teams.addProperty("whitelist", this.whitelistOn);
        if (this.whitelistOn) teams.add("whitelisted", array(names(this.whitelist)));
        teams.addProperty("spectators", this.spectators);
        if (this.spectators) teams.addProperty("max_starting_spectators", this.maxSpectators);
        teams.addProperty("server_slots", this.slots()); // players, alive or defeated and watching, and starting spectators
        teams.addProperty("defeated_players", id(this.defeated));
        if (this.defeated == Defeated.REASSIGN) teams.addProperty("defeated_players_join", id(this.defeatedTo));
        if (this.defeated == Defeated.DEFEATED_TEAM) {
            JsonObject entry = new JsonObject();
            entry.addProperty("name", this.defeatedTeam.name.trim());
            entry.addProperty("hive", false);
            entry.addProperty("players", id(this.defeatedAs));
            if (this.defeatedTeam.flag != null) entry.addProperty("flag", DEFEATED_FOLDER + "/flag.png");
            if (this.defeatedTeam.anthem != null) entry.addProperty("anthem", DEFEATED_FOLDER + "/anthem.ogg");
            teams.add("defeated_team", entry);
        }

        JsonObject world = new JsonObject();
        world.addProperty("world_name", state.getName().trim());
        world.addProperty("game_mode", "survival");
        world.addProperty("difficulty", state.getDifficulty().getKey());
        world.addProperty("commands", switch (this.commands) {
            case OFF -> "off";
            case ONLINE -> "online_vote";
            case PLAYER -> "player_vote";
        });
        if (this.commands != Commands.OFF) world.addProperty("command_vote_percent", this.votePercent);
        world.addProperty("starving_to_death", this.starvingKills);
        world.addProperty("seed", state.getSeed().isBlank() ? "random" : state.getSeed().trim());
        world.add("seed_biases", new JsonObject());
        world.addProperty("world_type", "default");
        world.addProperty("generate_structures", true);
        world.addProperty("bonus_chest", false);
        world.addProperty("data_packs", false);
        world.addProperty("experiments", false);
        world.addProperty("player_starting_resources", this.resources.id());
        if (this.insomniaDays > 0) world.addProperty("insomnia_days", this.insomniaDays);
        else world.addProperty("insomnia_days", "never");
        world.addProperty("sleeping_percentage", this.sleepingPercent);
        if (this.get(PLAYER_LIVES) == 0) world.addProperty("player_lives", "unlimited");
        else world.addProperty("player_lives", this.get(PLAYER_LIVES));
        if (this.get(TEAM_LIVES) == 0) world.addProperty("team_lives", "none");
        else world.addProperty("team_lives", this.get(TEAM_LIVES));
        world.addProperty("lives_drain", id(this.livesDrain));
        world.addProperty("buying_lives", this.buyLives);
        world.addProperty("spawning", id(this.spawning));
        if (this.spawning == Spawning.TEAMS) this.write(world, SPAWN_DISTANCE);
        world.addProperty("player_start_type", id(this.startType));
        this.write(world, FORFEIT_DAYS);

        JsonObject win = new JsonObject();
        JsonArray by = new JsonArray();
        for (Win way : Win.values()) {
            if (this.wins(way)) by.add(way == Win.TIME ? "time_limit" : id(way));
        }
        win.add("conditions", by);
        if (this.wins(Win.TIME)) {
            win.addProperty("length_days", this.lengthDays);
            win.add("tiebreakers", array(this.tiebreak == Tiebreak.SCORE_POPULATION ? List.of("score", "population") : List.of("population", "score")));
            win.addProperty("stalemate", id(this.stalemate));
        }
        win.addProperty("allied_victory", this.alliedVictory);
        if (!this.alliedVictory) {
            win.addProperty("joint_winners", id(this.jointWinners));
            if (this.jointWinners == JointWinners.SUDDEN_DEATH) win.addProperty(SUDDEN_DEATH_GRACE.id(), this.get(SUDDEN_DEATH_GRACE));
        }
        win.addProperty("after_win", id(this.afterWin));

        JsonObject hivecraft = new JsonObject();
        this.write(hivecraft, HIVE);
        hivecraft.addProperty("capturable_turtles", this.capturableTurtles);
        this.write(hivecraft, THREAT);
        hivecraft.addProperty("rare_drop_percent", RARE_DROP_PERCENT);

        JsonObject setup = new JsonObject();
        setup.add("system", system);
        setup.add("teams", teams);
        setup.add("network", network);
        setup.add("world", world);
        setup.add("win_conditions", win);
        setup.add("hivecraft", hivecraft);
        return new GsonBuilder().setPrettyPrinting().create().toJson(setup);
    }
}
