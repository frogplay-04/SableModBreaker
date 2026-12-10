package com.FrogPlay.sablemobbreaker.mixin.client;

import com.FrogPlay.sablemobbreaker.util.TwoHandedToolHelper;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Applies the vanilla crossbow-style two-handed hold to both player arms. */
@Mixin(HumanoidModel.class)
public abstract class TwoHandedToolPoseMixin<T extends LivingEntity> {
    @Inject(method = "setupAnim", at = @At("TAIL"))
    private void sablemobbreaker$applyTwoHandedToolPose(T entity, float limbSwing, float limbSwingAmount,
                                                       float ageInTicks, float netHeadYaw, float headPitch,
                                                       CallbackInfo ci) {
        if (!(entity instanceof Player player)
                || !TwoHandedToolHelper.isTwoHandedTool(player.getMainHandItem())) {
            return;
        }

        @SuppressWarnings("unchecked")
        HumanoidModel<T> model = (HumanoidModel<T>) (Object) this;
        HumanoidModel.ArmPose.CROSSBOW_HOLD.applyTransform(model, entity, HumanoidArm.LEFT);
        HumanoidModel.ArmPose.CROSSBOW_HOLD.applyTransform(model, entity, HumanoidArm.RIGHT);
    }
}
