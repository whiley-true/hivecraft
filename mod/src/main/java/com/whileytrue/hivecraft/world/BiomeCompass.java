package com.whileytrue.hivecraft.world;

import com.google.gson.JsonObject;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * The biome a player's held Nature's Compass has found, for the app's View Location window. The compass
 * wrote the biome's x and z on the screen; the game shows no coordinates, so that line now says they are
 * in HiveCraft (mixin/NaturesCompassOverlayMixin) and the app is told them with the player's own place
 * (Whereabouts), for that player alone.
 *
 * Nature's Compass is asked nothing: the compass in a hand keeps what it found on itself, and that is read
 * by name (its item, and its biome_id, compass_state, found_x and found_z), as Nature's Compass 3.0.3 has
 * them. Where the mod is not there, or names them otherwise, no player has a found biome.
 */
public final class BiomeCompass {
    /** Nature's Compass's number for a compass that has found its biome. */
    public static final int FOUND = 2;
    private static final String MOD = "naturescompass";

    private BiomeCompass() {
    }

    /** What the compass in the player's hand has found (the main hand's first, as Nature's Compass has it); null with none held, or one that has found nothing. */
    public static JsonObject held(Player player) {
        Item compass = BuiltInRegistries.ITEM.getOptional(ResourceLocation.fromNamespaceAndPath(MOD, "naturescompass")).orElse(null);
        if (compass == null) return null;
        ItemStack stack = player.getMainHandItem().is(compass) ? player.getMainHandItem() : player.getOffhandItem().is(compass) ? player.getOffhandItem() : null;
        if (stack == null) return null;
        return found(read(stack, "compass_state", Integer.class), read(stack, "found_x", Integer.class), read(stack, "found_z", Integer.class), read(stack, "biome_id", String.class));
    }

    /** What the app is told of a compass: biome (its id), x and z; null unless it has found its biome and says where. */
    public static JsonObject found(Integer state, Integer x, Integer z, String biome) {
        if (state == null || state != FOUND || x == null || z == null) return null;
        JsonObject found = new JsonObject();
        found.addProperty("biome", biome == null ? "" : biome);
        found.addProperty("x", x);
        found.addProperty("z", z);
        return found;
    }

    private static <T> T read(ItemStack stack, String name, Class<T> kind) {
        DataComponentType<?> type = BuiltInRegistries.DATA_COMPONENT_TYPE.get(ResourceLocation.fromNamespaceAndPath(MOD, name));
        Object value = type == null ? null : stack.get(type);
        return kind.isInstance(value) ? kind.cast(value) : null;
    }
}
