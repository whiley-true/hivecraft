package com.whileytrue.hivecraft;

import com.whileytrue.hivecraft.world.HostSettings;
import net.neoforged.neoforge.common.ModConfigSpec;

/** The mod's own settings file, {@code config/hivecraft-common.toml}. A world's setup is not here: see HostSettings. */
public final class HiveConfig {
    private HiveConfig() {}

    public static final ModConfigSpec SPEC;

    /** Fortron a force field's projector pays for one point of damage dealt to the field. 0: hits cost nothing. */
    public static final ModConfigSpec.IntValue FORTRON_PER_DAMAGE;
    /** Fortron a projector pays for each point of an explosion's power, for an explosion that reaches its field. */
    public static final ModConfigSpec.IntValue FORTRON_PER_EXPLOSION_POWER;
    /** Whether a mob kept from its target by a force field hits the field. */
    public static final ModConfigSpec.BooleanValue MOBS_HIT_FIELDS;
    /** Seconds a projector may run before it must recharge. 0: no limit. */
    public static final ModConfigSpec.IntValue MAX_RUN_SECONDS;
    /** Seconds a projector that has run its whole time stays off to recharge. */
    public static final ModConfigSpec.IntValue RECHARGE_SECONDS;
    /** Seconds a projector stays off after hits emptied it. */
    public static final ModConfigSpec.IntValue BREACH_SECONDS;
    /** Projectors one team may have placed. 0: no limit. */
    public static final ModConfigSpec.IntValue PROJECTORS_PER_TEAM;

    /** Team chests one team may have placed. 0: no limit. */
    public static final ModConfigSpec.IntValue CHESTS_PER_TEAM;
    /** Rows of nine slots a team's chest holds, 1 to 6. */
    public static final ModConfigSpec.IntValue CHEST_ROWS;
    /** Whether hoppers and other machines may put items into a team chest. They can never take any out. */
    public static final ModConfigSpec.BooleanValue MACHINES_FILL_CHESTS;

    /** Bytes a normal and an advanced ComputerCraft computer may store. 0: CC: Tweaked's own limit. */
    public static final ModConfigSpec.IntValue COMPUTER_SPACE_NORMAL;
    public static final ModConfigSpec.IntValue COMPUTER_SPACE_ADVANCED;
    /** What the energized blocks charge for their work. */
    public static final ModConfigSpec.IntValue ENERGIZED_FE_PER_LEVEL;
    public static final ModConfigSpec.IntValue ENERGIZED_XP_MB_PER_POINT;
    public static final ModConfigSpec.IntValue ENERGIZED_FE_PER_BREW;
    /** Energized Enchanting Tables and Energized Brewing Stands one team may have placed. 0: no limit. */
    public static final ModConfigSpec.IntValue ENCHANTING_TABLES_PER_TEAM;
    public static final ModConfigSpec.IntValue BREWING_STANDS_PER_TEAM;

    /** FE an awake HiveMind makes each tick. */
    public static final ModConfigSpec.IntValue HIVEMIND_POWER;
    /** FE a HiveMind holds before it stops making more. */
    public static final ModConfigSpec.IntValue HIVEMIND_BUFFER;
    /** Chunks each way from a hive's own chunk that are its land (hive/HiveLands). */
    public static final ModConfigSpec.IntValue HIVE_LAND_CHUNKS;

    /** Village waystones kept as their chunks generate, in a hundred; seconds a wild waystone takes to mine (compat/WaystoneRules). */
    public static final ModConfigSpec.IntValue VILLAGE_WAYSTONES_KEPT;
    public static final ModConfigSpec.IntValue WILD_WAYSTONE_SECONDS;

    /** Where the HiveCraft app answers for a game hosted from this computer. Read it with appAddress(). */
    public static final ModConfigSpec.ConfigValue<String> APP_ADDRESS;

    /** Where the HiveCraft app answers; where it is on the host's own computer if the file is not read yet. */
    public static String appAddress() {
        try {
            String address = APP_ADDRESS.get().trim();
            return address.isEmpty() ? HostSettings.DEFAULT_APP : address;
        } catch (IllegalStateException e) { // asked before the file was read
            return HostSettings.DEFAULT_APP;
        }
    }

    static {
        ModConfigSpec.Builder builder = new ModConfigSpec.Builder();
        builder.comment("The HiveCraft app, for a game hosted from this computer (Host Game).",
                "A server that runs on its own takes its app's address from hivecraft-server.json instead.")
                .push("app");
        APP_ADDRESS = builder
                .comment("Where the app answers: its address and port. Host Game on the title screen is greyed out until",
                        "the app answers here. The HiveCraft menu (cli.py) keeps the port in step with APP_PORT in its .env.")
                .define("address", HostSettings.DEFAULT_APP);
        builder.pop();
        builder.comment("Force fields (Modular Force Field System) can be hit, and every hit costs the projector Fortron.",
                "A projector that cannot pay is switched off and its field falls.",
                "A projector holds 500000 Fortron before capacity modules, and a small field costs from 5 a tick.")
                .push("force_fields");
        FORTRON_PER_DAMAGE = builder
                .comment("Fortron for one point of damage: a player's or a mob's hit, an arrow. 0 makes hits free.")
                .defineInRange("fortron_per_damage", 1000, 0, 1_000_000);
        FORTRON_PER_EXPLOSION_POWER = builder
                .comment("Fortron for each point of an explosion's power (a creeper is 3, TNT 4), paid once by every",
                        "projector with a field block in reach of the blast. 0 makes explosions free.")
                .defineInRange("fortron_per_explosion_power", 10000, 0, 10_000_000);
        MOBS_HIT_FIELDS = builder
                .comment("A mob with a target behind a force field, and within reach of the field, hits it once a second.")
                .define("mobs_hit_fields", true);
        MAX_RUN_SECONDS = builder
                .comment("Seconds a projector may be switched on before it must recharge. Time off gives time back at the",
                        "rate recharge_seconds sets, so a projector switched off early can run again at once, for less.",
                        "0: a projector runs for as long as it has Fortron.")
                .defineInRange("max_run_seconds", 600, 0, 86400);
        RECHARGE_SECONDS = builder
                .comment("Seconds a projector that has used its whole run time stays off. It cannot be switched on,",
                        "by hand, by redstone or by a computer, until the whole time is back.")
                .defineInRange("recharge_seconds", 600, 0, 86400);
        BREACH_SECONDS = builder
                .comment("Seconds a projector stays off after hits took more Fortron than it had.")
                .defineInRange("breach_seconds", 120, 0, 86400);
        PROJECTORS_PER_TEAM = builder
                .comment("How many projectors one team (FTB Teams; a player in no party is a team of one) may have placed.",
                        "Only a player can place one. 0: no limit.")
                .defineInRange("projectors_per_team", 1, 0, 1000);
        builder.pop();
        builder.comment("The team chest: every chest a team places opens the same store, and only that team can open one.",
                "The team is the one the player who placed it was on then (FTB Teams; a player in no party is a team of one).")
                .push("team_chests");
        CHESTS_PER_TEAM = builder
                .comment("How many team chests one team may have placed. Only a player can place one. 0: no limit.")
                .defineInRange("chests_per_team", 0, 0, 1000);
        CHEST_ROWS = builder
                .comment("Rows of nine slots in a team's store. Fewer rows later hides the rows past them; nothing in them is lost.")
                .defineInRange("rows", 3, 1, 6);
        MACHINES_FILL_CHESTS = builder
                .comment("Whether hoppers, pipes and turtles may put items into a team chest, which sends them to every",
                        "chest of that team. Nothing but a team member's hands ever takes items out. Off by default: the pack's",
                        "rule is that items do not travel without being carried, and anyone's hopper could fill a team's store.",
                        "Read when a chest is first looked at by a machine: restart the server after changing it.")
                .define("machines_can_fill", false);
        builder.pop();
        builder.comment("How many bytes a ComputerCraft computer (or turtle) may store, by its kind.",
                "CC: Tweaked has one limit for all of them (computer_space_limit); 0 here leaves a kind on that.",
                "A computer whose item carries its own capacity keeps it.").push("computers");
        COMPUTER_SPACE_NORMAL = builder.comment("Normal computers and turtles.")
                .defineInRange("space_normal", 500_000, 0, Integer.MAX_VALUE);
        COMPUTER_SPACE_ADVANCED = builder.comment("Advanced (and command) computers and turtles.")
                .defineInRange("space_advanced", 1_000_000, 0, Integer.MAX_VALUE);
        builder.pop();
        builder.comment("What the Energized Anvil, the Energized Enchanting Table and the Energized Brewing Stand charge for their work.",
                "An anvil's or a table's work is worth so many levels: an anvil's vanilla price, or the level a table enchants at.").push("energized");
        ENERGIZED_FE_PER_LEVEL = builder.comment("FE for every level the work is worth.")
                .defineInRange("fe_per_level", 1_000, 0, 100_000);
        ENERGIZED_XP_MB_PER_POINT = builder.comment("Millibuckets of liquid experience for one point of experience (Mob Grinding Utils: 20).")
                .defineInRange("xp_mb_per_point", 20, 0, 1_000);
        ENERGIZED_FE_PER_BREW = builder.comment("FE for one brew on the Energized Brewing Stand: one ingredient into up to three bottles (blaze powder is burnt besides, one for 20 brews).")
                .defineInRange("fe_per_brew", 2_000, 0, 100_000);
        ENCHANTING_TABLES_PER_TEAM = builder
                .comment("How many Energized Enchanting Tables one team may have placed. Only a player can place one. 0: no limit.")
                .defineInRange("enchanting_tables_per_team", 1, 0, 1000);
        BREWING_STANDS_PER_TEAM = builder
                .comment("How many Energized Brewing Stands one team may have placed. Only a player can place one. 0: no limit.")
                .defineInRange("brewing_stands_per_team", 1, 0, 1000);
        builder.pop();
        builder.comment("The HiveMind: once woken it powers itself, and gives what is left over to the cables beside it.")
                .push("hivemind");
        HIVEMIND_POWER = builder
                .comment("FE an awake HiveMind makes each tick. Weak on purpose: it is no generator. 0: none.")
                .defineInRange("power_per_tick", 20, 0, 100_000);
        HIVEMIND_BUFFER = builder
                .comment("FE a HiveMind holds. It stops making power when it is full.")
                .defineInRange("power_buffer", 4_000, 0, 10_000_000);
        HIVE_LAND_CHUNKS = builder
                .comment("How many chunks each way from its own chunk a team's hive has as land, where its colony can be founded.",
                        "Keep it in step with MineColonies' initialColonySize, which is what a new colony gets: 4 in the pack.")
                .defineInRange("land_chunks", 4, 1, 15);
        builder.pop();
        builder.comment("Waystones: the wild stones a world generates, which are what a team's own are made of.")
                .push("waystones");
        VILLAGE_WAYSTONES_KEPT = builder
                .comment("For a world with no setup (the setup's own number goes first: Village waystones kept, on the World page).",
                        "How many village waystones in a hundred are kept as their chunks generate. One that is not leaves a",
                        "Waystone Fragment where it stood. Worked out from the world's seed. 100: all are kept. 0: none.")
                .defineInRange("village_stones_kept", 50, 0, 100);
        WILD_WAYSTONE_SECONDS = builder
                .comment("Seconds a wild (mossy) waystone takes to mine. A diamond pickaxe gets its two fragments.")
                .defineInRange("wild_mining_seconds", 30, 1, 600);
        builder.pop();
        SPEC = builder.build();
    }
}
