package com.whileytrue.hivecraft.mixin;

import com.whileytrue.hivecraft.client.SelfieStick;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A player taking a selfie holds the arm with the camera out the way they look (client/SelfieStick). Set
 * once the game has posed the model, so nothing of its own moves the arm after: a player's sleeve, and
 * what they wear, take the arm's place from it later.
 */
@Mixin(HumanoidModel.class)
public abstract class SelfieArmMixin {
    @Shadow @Final public ModelPart head;
    @Shadow @Final public ModelPart rightArm;
    @Shadow @Final public ModelPart leftArm;

    @Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", at = @At("TAIL"))
    private void hivecraft$theSelfieArm(LivingEntity entity, float limbSwing, float limbSwingAmount, float ageInTicks, float netHeadYaw, float headPitch, CallbackInfo info) {
        SelfieStick.pose(entity, this.head, this.rightArm, this.leftArm);
    }
}
