package com.whileytrue.hivecraft.world;

import com.whileytrue.hivecraft.HiveConfig;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * HiveCraft's own settings for a world, kept in the world's data folder as hivecraft.dat. A world that was
 * not set up on the Host Game screen has none, and gets the game's own behaviour.
 *
 * The rules the mod enforces today are fields of their own. Everything else the host chose (teams, commands,
 * win conditions, starting resources) waits in the setup text until the part of HiveCraft that acts on it
 * is built.
 *
 * It keeps the world's link to the HiveCraft app as well (AppLink): where the app answers, the pairing key
 * the host typed, and the world's own id, made the first time it is asked for. The key is kept here and not
 * in the setup, which is shown and copied.
 *
 * It also keeps how far the world's start has come, for WorldStart: whether the pregeneration was begun and
 * whether it finished, and every player who has been online.
 */
public class HiveWorldData extends SavedData {
    private static final String NAME = "hivecraft";
    /** The mobs' difficulty has not begun to rise. */
    public static final float NO_DIFFICULTY = -1;

    private boolean starvingKills = true;
    private boolean afkStarves; // false = a player who is away gets no hungrier (Afk); a world from before mod 2.74.0 has it off
    private int afkSeconds = HostSettings.DEFAULT_AFK_SECONDS; // the Global AFK Detection Time (Afk); a world from before the setup had it has 90
    private int insomniaDays = HostSettings.VANILLA_INSOMNIA_DAYS;
    private int simulationDistance; // 0 = not set: the game's own
    private String setup = "";
    private String setupStamp = ""; // the app's stamp of the setup this world runs; blank = it has none (SetupSync)
    private String restartedFor = ""; // the stamp the world ran when it last restarted by itself; blank = it has not, or took a setup since (SetupRestart)
    private String app = ""; // where the app answers; blank = the address in the mod's settings file (HiveConfig.appAddress)
    private String appKey = ""; // the app's pairing key, as the host typed it; blank = not paired
    private String worldId = ""; // made the first time it is asked for
    private boolean pregenerationBegun;
    private boolean pregenerated;
    private boolean heldForDefeat; // a team was defeated and the host has not resumed the game since
    private int pregenerationPlace; // how many of the places to pregenerate round are done (FirstStart.centres)
    private long mapPulledAt = -1; // the game time of the last map pull; -1 = none yet (MapPull)
    private long mapPulledAtMillis = -1; // and the clock's
    private long startedAt = -1; // the game time at which the players were first let go; -1 = not yet
    private float difficulty = NO_DIFFICULTY;
    private final Set<String> seen = new HashSet<>(); // player names, in lower case
    private final Set<String> mapAsked = new HashSet<>(); // the ids of the players asked for their whole map once (MapPull)

    public static HiveWorldData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(new SavedData.Factory<>(HiveWorldData::new, HiveWorldData::load), NAME);
    }

    private static HiveWorldData load(CompoundTag tag, HolderLookup.Provider registries) {
        HiveWorldData data = new HiveWorldData();
        if (tag.contains("starvingKills")) data.starvingKills = tag.getBoolean("starvingKills");
        data.afkStarves = tag.getBoolean("afkStarves");
        if (tag.contains("afkSeconds")) data.afkSeconds = tag.getInt("afkSeconds");
        if (tag.contains("insomniaDays")) data.insomniaDays = tag.getInt("insomniaDays");
        data.simulationDistance = tag.getInt("simulationDistance");
        data.setup = tag.getString("setup");
        data.setupStamp = tag.getString("setupStamp");
        data.restartedFor = tag.getString("restartedFor");
        data.app = tag.getString("app");
        data.appKey = tag.getString("appKey");
        data.worldId = tag.getString("worldId");
        data.pregenerationBegun = tag.getBoolean("pregenerationBegun");
        data.pregenerated = tag.getBoolean("pregenerated");
        data.heldForDefeat = tag.getBoolean("held_for_defeat");
        data.pregenerationPlace = tag.getInt("pregenerationPlace");
        if (tag.contains("mapPulledAt")) data.mapPulledAt = tag.getLong("mapPulledAt");
        if (tag.contains("mapPulledAtMillis")) data.mapPulledAtMillis = tag.getLong("mapPulledAtMillis");
        if (tag.contains("startedAt")) data.startedAt = tag.getLong("startedAt");
        if (tag.contains("difficulty")) data.difficulty = tag.getFloat("difficulty");
        for (Tag name : tag.getList("seen", Tag.TAG_STRING)) data.seen.add(name.getAsString());
        for (Tag id : tag.getList("mapAsked", Tag.TAG_STRING)) data.mapAsked.add(id.getAsString());
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putBoolean("starvingKills", this.starvingKills);
        tag.putBoolean("afkStarves", this.afkStarves);
        tag.putInt("afkSeconds", this.afkSeconds);
        tag.putInt("insomniaDays", this.insomniaDays);
        tag.putInt("simulationDistance", this.simulationDistance);
        tag.putString("setup", this.setup);
        tag.putString("setupStamp", this.setupStamp);
        tag.putString("restartedFor", this.restartedFor);
        tag.putString("app", this.app);
        tag.putString("appKey", this.appKey);
        tag.putString("worldId", this.worldId);
        tag.putBoolean("pregenerationBegun", this.pregenerationBegun);
        tag.putBoolean("pregenerated", this.pregenerated);
        tag.putBoolean("held_for_defeat", this.heldForDefeat);
        tag.putInt("pregenerationPlace", this.pregenerationPlace);
        tag.putLong("mapPulledAt", this.mapPulledAt);
        tag.putLong("mapPulledAtMillis", this.mapPulledAtMillis);
        tag.putLong("startedAt", this.startedAt);
        tag.putFloat("difficulty", this.difficulty);
        ListTag names = new ListTag();
        this.seen.forEach(name -> names.add(StringTag.valueOf(name)));
        tag.put("seen", names);
        ListTag asked = new ListTag();
        this.mapAsked.forEach(id -> asked.add(StringTag.valueOf(id)));
        tag.put("mapAsked", asked);
        return tag;
    }

    void set(HostSettings settings) {
        this.starvingKills = settings.starvingKills();
        this.afkStarves = settings.afkStarves();
        this.afkSeconds = settings.afkSeconds();
        this.insomniaDays = settings.insomniaDays();
        this.simulationDistance = settings.simulationDistance();
        this.setup = settings.setup();
        this.app = settings.app().trim();
        this.appKey = settings.appKey().trim();
        this.setDirty();
    }

    /** Where the HiveCraft app answers for this world. */
    public String app() {
        return this.app.isBlank() ? HiveConfig.appAddress() : this.app;
    }

    void setApp(String address) {
        this.app = address.trim();
        this.setDirty();
    }

    /** The app's pairing key as the host typed it; blank = the world is not paired. */
    String appKey() {
        return this.appKey;
    }

    void setAppKey(String key) {
        this.appKey = key.trim();
        this.setDirty();
    }

    /** The world's own id, which the app knows it by. A copy of the world's folder is the same world. */
    public String worldId() {
        if (this.worldId.isBlank()) {
            this.worldId = java.util.UUID.randomUUID().toString();
            this.setDirty();
        }
        return this.worldId;
    }

    /** False = hunger stops at half a heart whatever the difficulty. */
    public boolean starvingKills() {
        return this.starvingKills;
    }

    /** False = a player who is away from their keyboard gets no hungrier and is not hurt by hunger (Afk). */
    public boolean afkStarves() {
        return this.afkStarves;
    }

    /** The Global AFK Detection Time: seconds a player neither moves, turns nor uses anything before they are away (Afk). */
    public int afkSeconds() {
        return this.afkSeconds;
    }

    /** Days without sleep before phantoms may come for a player. */
    public int insomniaDays() {
        return this.insomniaDays;
    }

    public void setSetup(String setup) {
        this.setup = setup;
        this.setDirty();
    }

    /** The app's stamp of the setup this world runs, sent back with every heartbeat; blank = none. */
    /** The stamp of the setup the world ran when it last restarted by itself to take another; blank = none. */
    public String restartedFor() {
        return this.restartedFor;
    }

    void setRestartedFor(String stamp) {
        this.restartedFor = stamp;
        this.setDirty();
    }

    public String setupStamp() {
        return this.setupStamp;
    }

    void setSetupStamp(String stamp) {
        this.setupStamp = stamp;
        this.setDirty();
    }

    /** Takes another setup in place of the one the world has, with the rules that are fields of their own. */
    void takeSetup(String setup, boolean starvingKills, boolean afkStarves, int afkSeconds, int insomniaDays, int simulationDistance) {
        this.setup = setup;
        this.starvingKills = starvingKills;
        this.afkStarves = afkStarves;
        this.afkSeconds = afkSeconds;
        this.insomniaDays = insomniaDays;
        if (simulationDistance > 0) this.simulationDistance = simulationDistance;
        this.setDirty();
    }

    void setSimulationDistance(int chunks) {
        this.simulationDistance = chunks;
        this.setDirty();
    }

    /** The world's simulation distance, chosen when it was set up and the host's to change since
     *  (LiveSettings); 0 = not set. */
    public int simulationDistance() {
        return this.simulationDistance;
    }

    /** The whole setup the host chose, as JSON; empty for a world not set up on the Host Game screen. */
    public String setup() {
        return this.setup;
    }

    /** Whether the pregeneration was ever started: one started and not finished is carried on with. */
    public boolean pregenerationBegun() {
        return this.pregenerationBegun;
    }

    void setPregenerationBegun() {
        this.pregenerationBegun = true;
        this.setDirty();
    }

    /** How many of the places the world is made round are done: a team's zone each, where teams have zones. */
    public int pregenerationPlace() {
        return this.pregenerationPlace;
    }

    void setPregenerationPlace(int done) {
        this.pregenerationPlace = done;
        this.setDirty();
    }

    /** When the players' maps were last asked for: the game time, or with `clock` the clock's milliseconds; -1 = never. */
    public long mapPulledAt(boolean clock) {
        return clock ? this.mapPulledAtMillis : this.mapPulledAt;
    }

    /** Whether this player has been asked for the whole of their map: each is once, when it is first drawn (MapPull). */
    public boolean mapAsked(java.util.UUID player) {
        return this.mapAsked.contains(player.toString());
    }

    void setMapAsked(java.util.UUID player) {
        if (this.mapAsked.add(player.toString())) this.setDirty();
    }

    void setMapPulled(long gameTime, long millis) {
        this.mapPulledAt = gameTime;
        this.mapPulledAtMillis = millis;
        this.setDirty();
    }

    /** Whether the world around spawn is made, or never had to be. */
    /** Whether the game is held because a team was defeated (WorldStart): until the host resumes it. */
    public boolean heldForDefeat() {
        return this.heldForDefeat;
    }

    public void setHeldForDefeat(boolean held) {
        if (this.heldForDefeat == held) return;
        this.heldForDefeat = held;
        this.setDirty();
    }

    public boolean pregenerated() {
        return this.pregenerated;
    }

    void setPregenerated() {
        this.pregenerated = true;
        this.setDirty();
    }

    /** The game time at which the players were first let go, which the forfeit is counted from; -1 = they
     *  have not been yet. */
    public long startedAt() {
        return this.startedAt;
    }

    void setStartedAt(long gameTime) {
        this.startedAt = gameTime;
        this.setDirty();
    }

    /** The mobs' difficulty as the pack's script last gave it; NO_DIFFICULTY = it has not begun to rise. */
    public float difficulty() {
        return this.difficulty;
    }

    void setDifficulty(float difficulty) {
        if (this.difficulty == difficulty) return;
        this.difficulty = difficulty;
        this.setDirty();
    }

    /** Whether the player of this name has ever been online in this world. */
    public boolean seen(String player) {
        return this.seen.contains(player.toLowerCase(Locale.ROOT));
    }

    void see(String player) {
        if (this.seen.add(player.toLowerCase(Locale.ROOT))) this.setDirty();
    }
}
