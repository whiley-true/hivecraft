package com.whileytrue.hivecraft.world;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.Map;
import net.minecraft.resources.ResourceLocation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * No advancements (since mod 2.73.0): the game's own and every mod's are taken out as the server reads
 * them (mixin/NoAdvancementsMixin), so there is none to earn, none on the advancements screen, and no
 * toast or chat line for one. The list of what went is pack/removed_advancements.xlsx.
 *
 * What goes is every advancement with something to show ("display"). What stays is the kind a player never
 * sees, which the game and its mods work by: the ones that unlock recipes in the recipe book, and the ones
 * a mod uses to notice something and run a function. One of those whose parent went stands alone, with no
 * parent: it had nothing of its parent's but a place on a screen it was never shown on. And an advancement
 * with something to show that unlocks a recipe (Trash Cans' are made so) stays too, with nothing to show.
 *
 * A player's file of what they had earned loses what is no longer there the next time it is saved.
 */
public final class NoAdvancements {
    private static final Logger LOG = LoggerFactory.getLogger("HiveCraft");

    private NoAdvancements() {
    }

    /** Takes every advancement with something to show out of what was read, and returns how many went. */
    public static int strip(Map<ResourceLocation, JsonElement> read) {
        int before = read.size();
        read.values().removeIf(one -> shown(one) && !unlocks(one));
        for (JsonElement one : read.values()) {
            if (!one.isJsonObject()) continue;
            JsonObject kept = one.getAsJsonObject();
            kept.remove("display");
            JsonElement parent = kept.get("parent");
            if (parent == null || !parent.isJsonPrimitive()) continue;
            ResourceLocation id = ResourceLocation.tryParse(parent.getAsString());
            if (id == null || !read.containsKey(id)) kept.remove("parent");
        }
        int gone = before - read.size();
        LOG.info("HiveCraft: {} advancements taken out of the game, {} unseen ones kept", gone, read.size());
        return gone;
    }

    /** Whether an advancement, as its file has it, is there to unlock a recipe in the recipe book. */
    public static boolean unlocks(JsonElement advancement) {
        if (!advancement.isJsonObject()) return false;
        JsonElement rewards = advancement.getAsJsonObject().get("rewards");
        return rewards != null && rewards.isJsonObject() && rewards.getAsJsonObject().has("recipes");
    }

    /** Whether an advancement, as its file has it, is one a player would be shown. */
    public static boolean shown(JsonElement advancement) {
        return advancement.isJsonObject() && advancement.getAsJsonObject().has("display");
    }
}
