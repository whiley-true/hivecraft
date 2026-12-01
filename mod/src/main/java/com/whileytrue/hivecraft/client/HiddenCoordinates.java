package com.whileytrue.hivecraft.client;

import java.util.regex.Pattern;
import net.minecraft.client.resources.language.I18n;

/** What the classes in the mixin package put in place of a position. Kept here because a mixin class is
 *  merged into the class it changes, and is no place for fields of its own. */
public final class HiddenCoordinates {
    private static final Pattern FTB_POSITION = Pattern.compile("^X: -?\\d+, Y: (\\?\\?|-?\\d+), Z: -?\\d+");
    private static final String JOURNEYMAP_POSITION = "jm.waypoint.slot.pos";

    private HiddenCoordinates() {
    }

    /** The line along the bottom of FTB Chunks' large map, "X: 1, Y: 2, Z: 3 | Plains | Grass Block",
     *  without its position and the bar after it. */
    public static String offFtbMapLine(String line) {
        if (line == null) return null;
        String rest = FTB_POSITION.matcher(line).replaceFirst("");
        return rest.startsWith(" | ") ? rest.substring(3) : rest;
    }

    /** A line of a waypoint's tooltip in JourneyMap's waypoint manager, in the player's language; the
     *  Position line gets a question mark for its position. */
    public static String journeyMapTooltipLine(String key, Object[] values) {
        return JOURNEYMAP_POSITION.equals(key) ? I18n.get(key, "?") : I18n.get(key, values);
    }
}
