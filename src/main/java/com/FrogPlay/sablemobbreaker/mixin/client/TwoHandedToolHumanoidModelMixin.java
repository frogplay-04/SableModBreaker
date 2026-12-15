package com.FrogPlay.sablemobbreaker.mixin.client;

import com.FrogPlay.sablemobbreaker.item.PlasmaCutterItem;
import com.FrogPlay.sablemobbreaker.item.WeldingTorchItem;
import com.FrogPlay.sablemobbreaker.util.TwoHandedToolHelper;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.HumanoidArm;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Applies the two-hand tool pose to the PlayerModel used by PlayerRenderer. */
@Mixin(PlayerModel.class)
public abstract class TwoHandedToolHumanoidModelMixin {
    @Inject(method = "setupAnim", at = @At("TAIL"), require = 1)
    private void sablemobbreaker$poseTwoHandedTool(LivingEntity entity,
                                                    float limbSwing,
                                                    float limbSwingAmount,
                                                    float ageInTicks,
                                                    float netHeadYaw,
                                                    float headPitch,
                                                    CallbackInfo ci) {
        // HumanoidModel.setupAnim is erased to LivingEntity in the target bytecode.
        // Keep this exact descriptor for Mixin, then narrow to a player at runtime.
        if (!(entity instanceof Player player)
                || !TwoHandedToolHelper.isTwoHandedTool(player.getMainHandItem())) {
            return;
        }

        HumanoidModel<?> model = (HumanoidModel<?>)(Object)this;
        ModelPart mainArm = player.getMainArm() == HumanoidArm.RIGHT ? model.rightArm : model.leftArm;
        ModelPart supportArm = player.getMainArm() == HumanoidArm.RIGHT ? model.leftArm : model.rightArm;

        boolean working = player.getMainHandItem().getItem() instanceof WeldingTorchItem
                ? WeldingTorchItem.isOn(player.getMainHandItem())
                : player.getMainHandItem().getItem() instanceof PlasmaCutterItem
                && PlasmaCutterItem.isOn(player.getMainHandItem());
        float motion = (float)Math.sin(ageInTicks * (working ? 0.85F : 0.16F))
                * (working ? 0.035F : 0.012F);

        // Dominant hand grips the rear handle; the opposite hand reaches the front handle.
        float mainSide = player.getMainArm() == HumanoidArm.RIGHT ? 1.0F : -1.0F;
        mainArm.xRot = -1.22F + motion;
        mainArm.yRot = -0.34F * mainSide;
        mainArm.zRot = 0.16F * mainSide;

        supportArm.xRot = -1.43F - motion * 0.65F;
        supportArm.yRot = 0.56F * mainSide;
        supportArm.zRot = -0.24F * mainSide;
    }
}
