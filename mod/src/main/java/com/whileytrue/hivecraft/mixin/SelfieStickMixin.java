package com.whileytrue.hivecraft.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.whileytrue.hivecraft.client.SelfieStick;
import net.minecraft.client.model.ArmedModel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The camera in the hand of a player taking a selfie is not drawn as the item it is: its stick is drawn in
 * its place, as long as it is held out just now (client/SelfieStick). Taken here, where the game is about
 * to draw what a hand holds, with the model's arm already where it will be.
 */
@Mixin(ItemInHandLayer.class)
public abstract class SelfieStickMixin {
    @Inject(method = "renderArmWithItem", at = @At("HEAD"), cancellable = true)
    private void hivecraft$theSelfieStick(LivingEntity entity, ItemStack stack, ItemDisplayContext context, HumanoidArm arm, PoseStack pose, MultiBufferSource buffer, int light,
            CallbackInfo info) {
        if (stack.isEmpty()) return;
        ArmedModel model = (ArmedModel) ((ItemInHandLayer<?, ?>) (Object) this).getParentModel();
        if (SelfieStick.drawn(model, entity, stack, arm, pose, buffer, light)) info.cancel();
    }
}
