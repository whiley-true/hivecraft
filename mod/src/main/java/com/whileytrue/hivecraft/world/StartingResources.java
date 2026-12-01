package com.whileytrue.hivecraft.world;

import java.util.Locale;

/** What each player is given when they first join. The lists themselves are still to be written. */
public enum StartingResources {
    MINIMAL, GENEROUS, QUICKSTART;

    /** The name in files and in the setup summary: minimal, generous, quickstart. */
    public String id() {
        return this.name().toLowerCase(Locale.ROOT);
    }

    public static StartingResources byId(String id) {
        for (StartingResources value : values()) {
            if (value.id().equals(id)) return value;
        }
        return MINIMAL;
    }
}
