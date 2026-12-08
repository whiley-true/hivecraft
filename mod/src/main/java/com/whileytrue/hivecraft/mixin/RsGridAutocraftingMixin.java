package com.whileytrue.hivecraft.mixin;

import com.refinedmods.refinedstorage.common.support.packet.PacketContext;
import com.refinedmods.refinedstorage.common.support.packet.c2s.AutocraftingRequestPacket;
import com.refinedmods.refinedstorage.common.support.packet.s2c.S2CPackets;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Autocrafting is ordered through the HiveCraft app, not from a Refined Storage grid (hive_setup.js header
 * point 22). Every craft a player orders in Refined Storage 2.0.9 (a grid's preview screen, JEI's craft
 * button through it) reaches the server as this packet; here it is refused, the player's screen is told
 * the order failed, and the player is told where to order instead. Previews still work, so a grid still
 * shows what a craft would take.
 *
 * <p>Not touched: Refined Storage's own API, which Advanced Peripherals' RS Bridge (craftItem, craftFluid,
 * craftChemical) calls directly, so a computer, and the app through one, can still order crafts.
 * {@code require} makes a changed packet fail at load.
 */
@Pseudo
@Mixin(value = AutocraftingRequestPacket.class, remap = false)
public abstract class RsGridAutocraftingMixin {
    @Inject(method = "handle", at = @At("HEAD"), cancellable = true, require = 1, remap = false)
    private static void hivecraft$appOnly(AutocraftingRequestPacket packet, PacketContext context, CallbackInfo ci) {
        if (context.getPlayer() instanceof ServerPlayer player) {
            S2CPackets.sendAutocraftingResponse(player, packet.id(), false);
            player.displayClientMessage(Component.literal("Autocrafting is ordered from the HiveCraft app."), true);
        }
        ci.cancel();
    }
}
