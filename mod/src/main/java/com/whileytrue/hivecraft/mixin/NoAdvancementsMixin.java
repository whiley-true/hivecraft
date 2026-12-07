package com.whileytrue.hivecraft.mixin;

import com.google.gson.JsonElement;
import com.whileytrue.hivecraft.world.NoAdvancements;
import java.util.Map;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.ServerAdvancementManager;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.profiling.ProfilerFiller;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The game has no advancements to earn (since mod 2.73.0): every one that would be shown, the game's own
 * and every mod's, is taken out of what the server reads before it makes anything of it
 * ({@link NoAdvancements}). The advancements screen is empty, and nothing is announced.
 */
@Mixin(ServerAdvancementManager.class)
public abstract class NoAdvancementsMixin {
    @Inject(method = "apply(Ljava/util/Map;Lnet/minecraft/server/packs/resources/ResourceManager;Lnet/minecraft/util/profiling/ProfilerFiller;)V", at = @At("HEAD"))
    private void hivecraft$noAdvancements(Map<ResourceLocation, JsonElement> read, ResourceManager resources, ProfilerFiller profiler, CallbackInfo info) {
        NoAdvancements.strip(read);
    }
}
