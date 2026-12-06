package com.whileytrue.hivecraft.mixin;

import com.whileytrue.hivecraft.client.Viewfinder;
import net.minecraft.client.KeyboardHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * While a camera's viewfinder is open, the keys it uses are its own (client/Viewfinder): a key it takes
 * goes no further, so nothing else that has the same key does its own thing as well. The pack has nearly
 * every letter bound to something (R reloads the shaders, V opens a backpack, F swaps hands), and a game's
 * own way of telling of a key comes after everything bound to it has already been told, too late to stop
 * any of it: so the key is taken here, where the game first hears of it.
 */
@Mixin(KeyboardHandler.class)
public abstract class ViewfinderKeysMixin {
    @Inject(method = "keyPress", at = @At("HEAD"), cancellable = true)
    private void hivecraft$theViewfindersKeys(long window, int key, int scancode, int action, int modifiers, CallbackInfo info) {
        if (Viewfinder.takes(key, action)) info.cancel();
    }
}
