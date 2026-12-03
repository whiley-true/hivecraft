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
        SPEC = builder.build();
    }
}
