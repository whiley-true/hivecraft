package com.whileytrue.hivecraft.world;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.common.ModConfigSpec;
import org.slf4j.Logger;

/**
 * The setup's rules for each raid, put to work. The raids are Custom Raids' (a mod of the pack), which reads
 * them from mccustomraids-raids.json in the config folder; the pack ships that file with its six raids.
 * When a server has started, a world with a setup has the file written again from the setup and Custom
 * Raids told to read it:
 *
 *   a raid the setup does not list in "raid_types" is switched off, and with "raids" off every raid is
 *   "raid_rules" gives, for a raid that can come: the mobs it is made of (any other is taken out of its
 *   waves, and a wave left with none is dropped; a raid left with no wave is switched off), the colony
 *   raid level it comes from, its weight in the draw, and whether it can come by day as well as by night
 *
 * The file as the pack shipped it is kept beside it the first time, as mccustomraids-raids.hivecraft-base.json,
 * and every writing starts from that copy: a mob unticked for one game is there again for the next.
 * A raid in the file that the setup knows nothing of is left as it is. A world with no setup, or a setup
 * from before it said anything of raids, changes nothing.
 *
 * The rest of what the setup says of raids is put to work at the same moment, in the two mods' own
 * settings, which each keeps in its file and reads as it goes:
 *
 *   raids on or off              MineColonies' enablecolonyraids, and Custom Raids' enableCustomRaids
 *   raid_difficulty (x)          Custom Raids' raidDifficultyMultiplier as it stands, and MineColonies'
 *                                raidDifficulty in step with it: 1.5x, the pack's own, is its 5 of 10
 *   nights between raids         MineColonies' average and minimum, which Custom Raids goes by too
 *   max_raiders                  MineColonies' maxRaiders (unlimited is its most, 400)
 *   raiders break blocks, doors  MineColonies' raidersbreakblocks and raidersbreakdoors
 *
 * Two things neither mod has a setting for are held here. The mods and single blocks the setup protects
 * are never broken by a raider, whatever the two settings above say (mixin/RaidBlocksMixin, where
 * MineColonies' raiders break their way through, and mixin/RaidDoorsMixin, where any mob breaks a door).
 * And with doors not to be broken, no mob inside a colony breaks one: Custom Raids' raiders are the game's
 * own zombies, which MineColonies' setting does not reach.
 *
 * Each half works without the other mod: MineColonies' settings need MineColonies, the raid file Custom Raids.
 */
public final class RaidRules {
    public static final String MOD = "mccustomraids";
    static final String FILE = "mccustomraids-raids.json";
    static final String BASE = "mccustomraids-raids.hivecraft-base.json";
    private static final Logger LOGGER = LogUtils.getLogger();

    private RaidRules() {
    }

    /** What a setup says of raids beside each raid's own rules.
     *  @param difficulty the multiple of the usual
     *  @param maxRaiders the most raiders in a raid; 0 = no limit
     *  @param mods       the mods whose blocks no raider breaks
     *  @param blocks     single blocks no raider breaks */
    public record Settings(boolean on, double difficulty, int average, int minimum, int maxRaiders, boolean breakBlocks, boolean breakDoors,
                           Set<String> mods, Set<ResourceLocation> blocks) {
    }

    /** MineColonies' most raiders in a raid: what "no limit" is set to. */
    public static final int MOST_RAIDERS = 400;
    private static volatile Settings settings; // of the world running; null = its setup says nothing of raids

    /** The raid settings a setup has; null where it says nothing of raids. What it leaves out is as the pack has it. */
    public static Settings read(String setup) {
        JsonObject raids = raidsOf(setup);
        if (raids == null) return null;
        try {
            JsonElement difficulty = JsonParser.parseString(setup).getAsJsonObject().getAsJsonObject("hivecraft").get("raid_difficulty");
            Set<String> mods = new HashSet<>();
            Set<ResourceLocation> blocks = new HashSet<>();
            if (raids.has("raid_protected_mods")) raids.getAsJsonArray("raid_protected_mods").forEach(mod -> mods.add(mod.getAsString()));
            if (raids.has("raid_protected_blocks")) raids.getAsJsonArray("raid_protected_blocks").forEach(block -> {
                ResourceLocation id = ResourceLocation.tryParse(block.getAsString());
                if (id != null) blocks.add(id);
            });
            return new Settings(!raids.has("raids") || raids.get("raids").getAsBoolean(),
                    difficulty != null && difficulty.isJsonPrimitive() && difficulty.getAsJsonPrimitive().isNumber() ? difficulty.getAsDouble() : 1.5,
                    number(raids, "raid_nights_average", 14), number(raids, "raid_nights_minimum", 10), number(raids, "max_raiders", 0),
                    flag(raids, "raiders_break_blocks"), flag(raids, "raiders_break_doors"), Set.copyOf(mods), Set.copyOf(blocks));
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** A number, or the fallback where there is none or a word stands in its place ("unlimited"). */
    private static int number(JsonObject from, String name, int fallback) {
        JsonElement value = from.get(name);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber() ? value.getAsInt() : fallback;
    }

    private static boolean flag(JsonObject from, String name) {
        return !from.has(name) || from.get(name).getAsBoolean();
    }

    /** MineColonies' raid difficulty, 0 to 10, for a multiple of the usual: 1.5x, the pack's own, is 5. */
    public static int coloniesDifficulty(double multiple) {
        return (int) Math.max(0, Math.min(10, Math.round(multiple * 5 / 1.5)));
    }

    /** Whether no raider may break this block: it is of a mod the setup protects, or one of the blocks it names. */
    public static boolean spared(BlockState state) {
        Settings now = settings;
        if (now == null) return false;
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        return now.mods().contains(id.getNamespace()) || now.blocks().contains(id);
    }

    /** Whether doors are not to be broken by raiders at all: the setup says so, or it has raids off. */
    public static boolean doorsHold() {
        Settings now = settings;
        return now != null && (!now.on() || !now.breakDoors());
    }

    /** For the tests: the settings to go by, in place of the setup's. */
    public static void set(Settings now) {
        settings = now;
    }

    public static void stopped() {
        settings = null;
    }

    public static void applyTo(MinecraftServer server) {
        put(HiveWorldData.get(server).setup());
    }

    /** Puts what a setup says of raids to work: in this mod, in MineColonies' settings, and in Custom Raids' settings and its file of raids. */
    public static void put(String setup) {
        settings = read(setup);
        if (settings == null) return;
        if (ModList.get().isLoaded("minecolonies")) colonies(settings);
        if (!ModList.get().isLoaded(MOD)) return;
        customRaids(settings);
        JsonObject raids = raidsOf(setup);
        Path file = FMLPaths.CONFIGDIR.get().resolve(FILE), base = FMLPaths.CONFIGDIR.get().resolve(BASE);
        try {
            if (!Files.isRegularFile(file)) return;
            if (!Files.isRegularFile(base)) Files.copy(file, base);
            JsonObject written = apply(JsonParser.parseString(Files.readString(base)).getAsJsonObject(), raids);
            Files.writeString(file, new GsonBuilder().setPrettyPrinting().create().toJson(written));
            Class.forName("com.example.customraids.config.DynamicRaidTypeManager").getMethod("reload").invoke(null);
            LOGGER.info("HiveCraft: the raids are as the setup has them");
        } catch (IOException | ReflectiveOperationException | RuntimeException e) {
            LOGGER.warn("HiveCraft could not put the setup's raid rules to work, so the raids are as their file has them", e);
        }
    }

    /** Sets one of a mod's own settings, and has it written to its file, where it is not that already. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void set(Object holder, Class<?> in, String field, Object value) throws ReflectiveOperationException {
        ModConfigSpec.ConfigValue setting = (ModConfigSpec.ConfigValue) in.getField(field).get(holder);
        if (value.equals(setting.get())) return;
        setting.set(value);
        setting.save();
    }

    /** MineColonies' own raid settings, as the setup has them. It is reached by name: its settings are of a library not compiled against. */
    private static void colonies(Settings now) {
        try {
            Class<?> api = Class.forName("com.minecolonies.api.IMinecoloniesAPI");
            Object config = api.getMethod("getConfig").invoke(api.getMethod("getInstance").invoke(null));
            Object server = config.getClass().getMethod("getServer").invoke(config);
            Class<?> in = server.getClass();
            set(server, in, "enableColonyRaids", now.on());
            set(server, in, "raidDifficulty", coloniesDifficulty(now.difficulty()));
            set(server, in, "averageNumberOfNightsBetweenRaids", Math.max(1, Math.min(50, now.average())));
            set(server, in, "minimumNumberOfNightsBetweenRaids", Math.max(1, Math.min(30, now.minimum())));
            set(server, in, "maxRaiders", now.maxRaiders() <= 0 ? MOST_RAIDERS : Math.max(6, Math.min(MOST_RAIDERS, now.maxRaiders())));
            set(server, in, "raidersbreakblocks", now.breakBlocks());
            set(server, in, "raidersbreakdoors", now.breakDoors());
            LOGGER.info("HiveCraft: MineColonies' raids are as the setup has them");
        } catch (ReflectiveOperationException | RuntimeException e) {
            LOGGER.warn("HiveCraft could not set MineColonies' raid settings, so they are as its file has them", e);
        }
    }

    /** One of MineColonies' own raid settings as it stands, by the name of its field (raidDifficulty); null where it cannot be read. */
    public static Object coloniesSetting(String field) {
        try {
            Class<?> api = Class.forName("com.minecolonies.api.IMinecoloniesAPI");
            Object config = api.getMethod("getConfig").invoke(api.getMethod("getInstance").invoke(null));
            Object server = config.getClass().getMethod("getServer").invoke(config);
            return ((ModConfigSpec.ConfigValue<?>) server.getClass().getField(field).get(server)).get();
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    /** One of Custom Raids' own settings as it stands, by the name of its field (RAID_DIFFICULTY_MULTIPLIER); null where it cannot be read. */
    public static Object customRaidsSetting(String field) {
        try {
            return ((ModConfigSpec.ConfigValue<?>) Class.forName("com.example.customraids.config.CustomRaidConfig").getField(field).get(null)).get();
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    /** Custom Raids' own settings: whether it sends raids at all, and how much stronger than usual its raiders are. */
    private static void customRaids(Settings now) {
        try {
            Class<?> config = Class.forName("com.example.customraids.config.CustomRaidConfig");
            set(null, config, "ENABLE_CUSTOM_RAIDS", now.on());
            set(null, config, "RAID_DIFFICULTY_MULTIPLIER", Math.max(0.5, Math.min(5.0, now.difficulty())));
        } catch (ReflectiveOperationException | RuntimeException e) {
            LOGGER.warn("HiveCraft could not set Custom Raids' settings, so they are as its file has them", e);
        }
    }

    /** What a setup says of raids ("hivecraft.raids"), or null: it says nothing. */
    public static JsonObject raidsOf(String setup) {
        try {
            JsonElement raids = JsonParser.parseString(setup).getAsJsonObject().getAsJsonObject("hivecraft").get("raids");
            return raids != null && raids.isJsonObject() ? raids.getAsJsonObject() : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Custom Raids' file, from the one the pack shipped, as the setup's raids have it. */
    public static JsonObject apply(JsonObject shipped, JsonObject raids) {
        JsonObject written = shipped.deepCopy();
        boolean on = !raids.has("raids") || raids.get("raids").getAsBoolean();
        Set<String> can = new HashSet<>();
        boolean listed = raids.has("raid_types") && raids.get("raid_types").isJsonArray();
        if (listed) raids.getAsJsonArray("raid_types").forEach(type -> can.add(type.getAsString()));
        JsonObject rules = raids.has("raid_rules") && raids.get("raid_rules").isJsonObject() ? raids.getAsJsonObject("raid_rules") : new JsonObject();
        if (!written.has("raidTypes")) return written;
        for (JsonElement each : written.getAsJsonArray("raidTypes")) {
            JsonObject raid = each.getAsJsonObject();
            String id = raid.get("id").getAsString();
            if (!on) {
                raid.addProperty("enabled", false);
                continue;
            }
            if (listed) raid.addProperty("enabled", can.contains(id));
            if (!rules.has(id) || !rules.get(id).isJsonObject()) continue;
            JsonObject rule = rules.getAsJsonObject(id);
            if (rule.has("min_colony_level")) raid.addProperty("minColonyRaidLevel", rule.get("min_colony_level").getAsInt());
            if (rule.has("weight")) raid.addProperty("weight", rule.get("weight").getAsInt());
            if (rule.has("by_day")) {
                boolean byDay = rule.get("by_day").getAsBoolean();
                raid.addProperty("allowDaySpawn", byDay);
                raid.addProperty("spawnTimeMode", byDay ? "both" : "night_only");
            }
            if (rule.has("mobs") && rule.get("mobs").isJsonArray()) {
                Set<String> mobs = new HashSet<>();
                rule.getAsJsonArray("mobs").forEach(mob -> mobs.add(mob.getAsString()));
                if (raid.has("spawnEntries")) raid.add("spawnEntries", only(raid.getAsJsonArray("spawnEntries"), mobs));
                JsonArray waves = new JsonArray();
                if (raid.has("waves")) {
                    for (JsonElement wave : raid.getAsJsonArray("waves")) {
                        JsonObject kept = wave.getAsJsonObject();
                        kept.add("spawnEntries", only(kept.getAsJsonArray("spawnEntries"), mobs));
                        if (!kept.getAsJsonArray("spawnEntries").isEmpty()) waves.add(kept);
                    }
                    raid.add("waves", waves);
                    // the raid's own list is its first wave's: Custom Raids keeps the two in step
                    if (!waves.isEmpty()) raid.add("spawnEntries", waves.get(0).getAsJsonObject().getAsJsonArray("spawnEntries").deepCopy());
                }
                if (waves.isEmpty()) raid.addProperty("enabled", false);
            }
        }
        return written;
    }

    private static JsonArray only(JsonArray entries, Set<String> mobs) {
        JsonArray kept = new JsonArray();
        if (entries != null) entries.forEach(entry -> {
            if (mobs.contains(entry.getAsJsonObject().get("entityId").getAsString())) kept.add(entry);
        });
        return kept;
    }
}
