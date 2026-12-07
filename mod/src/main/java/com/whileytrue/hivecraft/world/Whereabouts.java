package com.whileytrue.hivecraft.world;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.Locale;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

/**
 * Where the players the app watches are, as the app is told it ten times a second while it watches anyone
 * (AppLink.tellPlaces, POST /api/game/locations). A player is watched while their View Location window is
 * open in the app, which shows them their own position and nobody else's: the game itself shows no
 * coordinates (WorldRules, the mixins). For each watched player who is in the game:
 *
 *   name, dimension ("minecraft:overworld"), x, y, z (their feet, to a thousandth of a block), facing
 *   ("north", "east", "south", "west"), yaw (the way they face in degrees as the game counts them, -180 to
 *   180: 0 south, 90 west, 180 or -180 north, -90 east) and biome (the id of the biome they stand in), both
 *   since mod 2.74.0, and target: the block they look at within REACH blocks, as the
 *   game's own debug screen has it (x, y, z, block: its id, name: as the game shows it); left out when
 *   they look at none; and compass: the biome the Nature's Compass in their hand has found (biome: its
 *   id, x, z; BiomeCompass), left out when they hold none or it has found nothing
 */
public final class Whereabouts {
    /** How far a looked-at block may be: as the debug screen's. */
    public static final double REACH = 20.0;

    private Whereabouts() {
    }

    /** @param watched the names the app watches, in lower case */
    static JsonArray of(MinecraftServer server, Set<String> watched) {
        JsonArray list = new JsonArray();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (watched.contains(player.getGameProfile().getName().toLowerCase(Locale.ROOT))) list.add(place(player));
        }
        return list;
    }

    public static JsonObject place(Player player) {
        JsonObject place = new JsonObject();
        place.addProperty("name", player.getGameProfile().getName());
        place.addProperty("dimension", player.level().dimension().location().toString());
        place.addProperty("x", rounded(player.getX()));
        place.addProperty("y", rounded(player.getY()));
        place.addProperty("z", rounded(player.getZ()));
        place.addProperty("facing", player.getDirection().getName());
        place.addProperty("yaw", Math.round(Mth.wrapDegrees(player.getYRot()) * 10.0F) / 10.0);
        player.level().getBiome(player.blockPosition()).unwrapKey().ifPresent(biome -> place.addProperty("biome", biome.location().toString()));
        HitResult seen = player.pick(REACH, 1.0F, false);
        if (seen instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
            BlockPos pos = hit.getBlockPos();
            BlockState state = player.level().getBlockState(pos);
            JsonObject target = new JsonObject();
            target.addProperty("x", pos.getX());
            target.addProperty("y", pos.getY());
            target.addProperty("z", pos.getZ());
            target.addProperty("block", BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString());
            target.addProperty("name", state.getBlock().getName().getString());
            place.add("target", target);
        }
        JsonObject compass = BiomeCompass.held(player);
        if (compass != null) place.add("compass", compass);
        return place;
    }

    private static double rounded(double value) {
        return Math.round(value * 1000.0) / 1000.0;
    }
}
