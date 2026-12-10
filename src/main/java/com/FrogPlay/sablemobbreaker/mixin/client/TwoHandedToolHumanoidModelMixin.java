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

/** Places both arms on the two grips of the plasma cutter / welding torch. */
@Mixin(HumanoidModel.class)
public abstract class TwoHandedToolHumanoidModelMixin<T extends LivingEntity> {
    @Shadow @Final public ModelPart rightArm;
    @Shadow @Final public ModelPart leftArm;

    @Inject(method = "setupAnim", at = @At("TAIL"))
    private void sablemobbreaker$poseTwoHandedTool(T entity,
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

        // The item models are turned sideways so their two grips sit across the
        // player's chest. Both arms therefore point forward, with a slight
        // inward angle to meet the handles instead of using the crossed
        // crossbow pose (which makes the hands miss the grips).
        this.rightArm.xRot = -1.38F;
        this.rightArm.yRot = -0.08F;
        this.rightArm.zRot = 0.10F;

        this.leftArm.xRot = -1.38F;
        this.leftArm.yRot = 0.08F;
        this.leftArm.zRot = -0.10F;
    }
}
