package com.FrogPlay.sablemobbreaker.mixin.client;

import com.FrogPlay.sablemobbreaker.util.TwoHandedToolHelper;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.entity.HumanoidArm;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Applies the two-hand tool pose to the actual PlayerModel used by PlayerRenderer. */
@Mixin(PlayerModel.class)
public abstract class TwoHandedToolHumanoidModelMixin {
    @Inject(method = "setupAnim", at = @At("TAIL"), require = 1)
    private void sablemobbreaker$poseTwoHandedTool(AbstractClientPlayer player,
                                                    float limbSwing,
                                                    float limbSwingAmount,
                                                    float ageInTicks,
                                                    float netHeadYaw,
                                                    float headPitch,
                                                    CallbackInfo ci) {
        if (!TwoHandedToolHelper.isTwoHandedTool(player.getMainHandItem())) return;

        HumanoidModel<?> model = (HumanoidModel<?>)(Object)this;
        ModelPart mainArm = player.getMainArm() == HumanoidArm.RIGHT ? model.rightArm : model.leftArm;
        ModelPart supportArm = player.getMainArm() == HumanoidArm.RIGHT ? model.leftArm : model.rightArm;

        // The main/right hand grips the rear handle; the opposite hand reaches the forward support handle.
        float mainSide = player.getMainArm() == HumanoidArm.RIGHT ? 1.0F : -1.0F;
        boolean working = player.getMainHandItem().getItem() instanceof com.FrogPlay.sablemobbreaker.item.WeldingTorchItem
                ? com.FrogPlay.sablemobbreaker.item.WeldingTorchItem.isOn(player.getMainHandItem())
                : player.getMainHandItem().getItem() instanceof com.FrogPlay.sablemobbreaker.item.PlasmaCutterItem
                && com.FrogPlay.sablemobbreaker.item.PlasmaCutterItem.isOn(player.getMainHandItem());
        float motion = (float) Math.sin(ageInTicks * (working ? 0.85F : 0.16F)) * (working ? 0.035F : 0.012F);

        // The dominant hand grips the rear handle; the support hand reaches the front handle.
        mainArm.xRot = -1.22F + motion;
        mainArm.yRot = -0.34F * mainSide;
        mainArm.zRot = 0.16F * mainSide;

        supportArm.xRot = -1.43F - motion * 0.65F;
        supportArm.yRot = 0.56F * mainSide;
        supportArm.zRot = -0.24F * mainSide;
    }
}
