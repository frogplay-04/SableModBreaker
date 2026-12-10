package com.FrogPlay.sablemobbreaker.mixin.client;

import com.FrogPlay.sablemobbreaker.util.TwoHandedToolHelper;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * First-person support-hand rendering for the two large Sable tools.
 * The vanilla offhand item (for example a shield) is suppressed while one of
 * the tools occupies the main hand, then the empty support arm is drawn in a
 * fixed pose reaching toward the tool's forward grip.
 */
@Mixin(ItemInHandRenderer.class)
public abstract class TwoHandedFirstPersonHandMixin {

    @Inject(method = "renderArmWithItem", at = @At("HEAD"), cancellable = true)
    private void sablemobbreaker$hideOffhandItem(AbstractClientPlayer player,
                                                  float partialTick,
                                                  float pitch,
                                                  InteractionHand hand,
                                                  float swingProgress,
                                                  ItemStack stack,
                                                  float equipProgress,
                                                  PoseStack poseStack,
                                                  MultiBufferSource buffer,
                                                  int packedLight,
                                                  CallbackInfo ci) {
        if (hand == InteractionHand.OFF_HAND
                && TwoHandedToolHelper.isTwoHandedTool(player.getMainHandItem())) {
            ci.cancel();
        }
    }

    @Inject(method = "renderHandsWithItems", at = @At("TAIL"))
    private void sablemobbreaker$renderSupportArm(float partialTick,
                                                   PoseStack poseStack,
                                                   MultiBufferSource.BufferSource buffer,
                                                   LocalPlayer player,
                                                   int packedLight,
                                                   CallbackInfo ci) {
        if (!TwoHandedToolHelper.isTwoHandedTool(player.getMainHandItem())) {
            return;
        }

        HumanoidArm supportArm = player.getMainArm().getOpposite();
        float towardMainHand = player.getMainArm() == HumanoidArm.RIGHT ? 1.0F : -1.0F;

        poseStack.pushPose();
        // Move the normally off-screen support arm inward and slightly forward
        // so its hand meets the auxiliary grip instead of remaining at the side.
        poseStack.translate(0.30F * towardMainHand, 0.08F, -0.20F);
        poseStack.mulPose(Axis.ZP.rotationDegrees(18.0F * towardMainHand));
        poseStack.mulPose(Axis.XP.rotationDegrees(-12.0F));

        ((ItemInHandRendererAccessor)(Object)this).sablemobbreaker$renderPlayerArm(
                poseStack,
                buffer,
                packedLight,
                0.0F,
                0.0F,
                supportArm
        );
        poseStack.popPose();
    }
}
