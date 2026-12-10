package com.FrogPlay.sablemobbreaker.mixin.client;

import com.FrogPlay.sablemobbreaker.util.TwoHandedToolHelper;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Keeps the off-hand free in third person while a two-handed tool is held. */
@Mixin(ItemInHandLayer.class)
public abstract class TwoHandedToolOffhandRenderMixin {
    @Inject(method = "renderArmWithItem", at = @At("HEAD"), cancellable = true)
    private void sablemobbreaker$hideOffhandItem(LivingEntity entity, ItemStack stack,
                                                  ItemDisplayContext displayContext, HumanoidArm arm,
                                                  PoseStack poseStack, MultiBufferSource buffer,
                                                  int packedLight, CallbackInfo ci) {
        if (entity instanceof Player player
                && arm != player.getMainArm()
                && TwoHandedToolHelper.isTwoHandedTool(player.getMainHandItem())) {
            ci.cancel();
        }
    }
}
