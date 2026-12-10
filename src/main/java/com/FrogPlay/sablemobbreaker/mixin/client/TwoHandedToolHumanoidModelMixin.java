package com.FrogPlay.sablemobbreaker.mixin.client;

import com.FrogPlay.sablemobbreaker.util.TwoHandedToolHelper;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Keeps both arms attached to the torso while a two-handed Geo tool is held.
 * Vanilla's crossbow arm pose adds head pitch/yaw to both arm rotations; this
 * removes only that head contribution so looking up/down does not pull the
 * support hand off the forward grip.
 */
@Mixin(HumanoidModel.class)
public abstract class TwoHandedToolHumanoidModelMixin<T extends LivingEntity> {
    @Shadow @Final public ModelPart head;
    @Shadow @Final public ModelPart rightArm;
    @Shadow @Final public ModelPart leftArm;

    @Inject(method = "setupAnim", at = @At("TAIL"))
    private void sablemobbreaker$lockToolArmsToBody(T entity,
                                                    float limbSwing,
                                                    float limbSwingAmount,
                                                    float ageInTicks,
                                                    float netHeadYaw,
                                                    float headPitch,
                                                    CallbackInfo ci) {
        if (!(entity instanceof Player player)
                || !TwoHandedToolHelper.isTwoHandedTool(player.getMainHandItem())) {
            return;
        }

        this.rightArm.xRot -= this.head.xRot;
        this.rightArm.yRot -= this.head.yRot;
        this.leftArm.xRot -= this.head.xRot;
        this.leftArm.yRot -= this.head.yRot;
    }
}
