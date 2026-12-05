package com.whileytrue.hivecraft.hive;

/**
 * The modules a team can fit to its HiveMind, each an item of its own ({@code <id>_module}). A basic
 * module works inside the hive's boundary; an advanced one reaches beyond it or builds on another.
 * What each does is not built yet: for now a module can be made and fitted, and that is all.
 */
public enum HiveModule {
    RC("rc", false),
    CHAT("chat", false),
    PLAYER("player", false),
    INVENTORY("inventory", false),
    STORAGE("storage", false),
    CRAFTING("crafting", false),
    ENERGY("energy", false),
    COLONY("colony", false),
    SURVEY("survey", false),
    MAPPING("mapping", false),
    TRANSIT("transit", false),
    AUDIO("audio", false),
    MAGIC("magic", false),
    GPS("gps", true),
    AR("ar", true),
    AUTOMATION("automation", true),
    SECURITY("security", true),
    API("api", true),
    DIPLOMACY("diplomacy", true),
    RECALL("recall", true),
    RELAY("relay", true);

    private final String id;
    private final boolean advanced;

    HiveModule(String id, boolean advanced) {
        this.id = id;
        this.advanced = advanced;
    }

    /** The module's own name, as the app is told it: {@code rc}. */
    public String id() {
        return id;
    }

    /** The item's name in the registry: {@code rc_module}. */
    public String itemName() {
        return id + "_module";
    }

    /** The modules that must be fitted before this one can be. */
    public java.util.Set<HiveModule> requires() {
        return this == AUTOMATION ? java.util.EnumSet.of(RC, CRAFTING) : java.util.EnumSet.noneOf(HiveModule.class);
    }

    /** Whether the module is built on the advanced casing. */
    public boolean advanced() {
        return advanced;
    }
}
