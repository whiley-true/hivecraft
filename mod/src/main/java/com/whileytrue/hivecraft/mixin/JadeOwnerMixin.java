package com.whileytrue.hivecraft.mixin;

import com.whileytrue.hivecraft.client.TeamRadar;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Of a tamed animal Jade says whose it is, by the owner's name: the one other place it names a player.
 *  The line is written only where the owner is the viewer or on the viewer's team (TeamRadar.ownerShown):
 *  the name Jade is about to write, which the server gave it, is looked at as the line is made, and the
 *  line is not added for anyone else's animal, nor where the name was not seen. Written against Jade 15.10.0. */
@Pseudo
@Mixin(targets = "snownee.jade.addon.vanilla.AnimalOwnerProvider", remap = false)
public abstract class JadeOwnerMixin {
    private static final String WRITES = "appendTooltip(Lsnownee/jade/api/ITooltip;Lsnownee/jade/api/EntityAccessor;Lsnownee/jade/api/config/IPluginConfig;)V";

    @ModifyArg(method = WRITES, remap = false, index = 1, at = @At(value = "INVOKE", remap = false,
            target = "Lnet/minecraft/network/chat/Component;translatable(Ljava/lang/String;[Ljava/lang/Object;)Lnet/minecraft/network/chat/MutableComponent;"))
    private Object[] hivecraft$owner(Object[] words) {
        TeamRadar.ownerNamed(words != null && words.length > 0 ? String.valueOf(words[0]) : null);
        return words;
    }

    @Inject(method = WRITES, remap = false, cancellable = true, at = @At(value = "INVOKE", remap = false,
            target = "Lsnownee/jade/api/ITooltip;add(Lnet/minecraft/network/chat/Component;)V"))
    private void hivecraft$teamMatesOnly(CallbackInfo info) {
        if (!TeamRadar.ownerShown()) info.cancel();
    }
}
