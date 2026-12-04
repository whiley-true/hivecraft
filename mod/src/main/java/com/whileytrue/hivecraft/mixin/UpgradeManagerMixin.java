package com.whileytrue.hivecraft.mixin;

import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * A stack of upgrade items on a turtle's upgrade slot no longer crashes the game.
 *
 * <p>CC: Tweaked 1.121.0 asks {@code UpgradeManager.get} which upgrade an item is, and that keeps
 * a copy of the item in an {@code UpgradeData}, which throws "must be of size 1" for a stack of
 * two or more. The upgrade slot in the turtle's screen ({@code UpgradeSlot.mayPlace}) hands it
 * whatever is on the cursor, so clicking the slot with a stack of modems threw on the render
 * thread and on the server thread. The lookup only ever means one item, so it gets one.
 *
 * <p>Written against CC: Tweaked 1.121.0; {@code require} makes a changed method fail at load.
 */
@Mixin(targets = "dan200.computercraft.impl.UpgradeManager", remap = false)
public abstract class UpgradeManagerMixin {
    @ModifyVariable(method = "get", at = @At("HEAD"), argsOnly = true, require = 1, remap = false)
    private ItemStack hivecraft$oneOfAStack(ItemStack stack) {
        return stack.getCount() > 1 ? stack.copyWithCount(1) : stack;
    }
}
