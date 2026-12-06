package com.whileytrue.hivecraft.mixin;

import com.whileytrue.hivecraft.turtle.TurtleOwners;
import com.whileytrue.hivecraft.world.PocketLimit;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ResultSlot;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A team with as many chunk-loading turtles as it may have can craft no more ({@link TurtleOwners}): the
 * turtle stays in the crafting grid's result slot, with a line saying why. A recipe does not know who
 * crafts, so it is the taking that is refused, on the server; the player's own game may show the turtle on
 * the cursor for a moment before the server puts it right.
 *
 * The same holds a player to their one pocket computer ({@link PocketLimit}): one who has theirs, or a
 * world with none, can take no other out of the grid.
 */
@Mixin(Slot.class)
public abstract class CraftedLoaderMixin {
    @Shadow
    public abstract ItemStack getItem();

    @Inject(method = "mayPickup", at = @At("HEAD"), cancellable = true)
    private void hivecraft$noMoreLoaders(Player player, CallbackInfoReturnable<Boolean> may) {
        if (!((Object) this instanceof ResultSlot) || !(player instanceof ServerPlayer) || !ModList.get().isLoaded("computercraft")) return;
        if (!TurtleOwners.mayCraft(player, this.getItem()) || !PocketLimit.mayCraft(player, this.getItem())) may.setReturnValue(false);
    }
}
