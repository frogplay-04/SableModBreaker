package com.FrogPlay.sablemobbreaker.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.entity.HumanoidArm;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(ItemInHandRenderer.class)
public interface ItemInHandRendererAccessor {
    @Invoker("renderPlayerArm")
    void sablemobbreaker$renderPlayerArm(PoseStack poseStack, MultiBufferSource buffer, int packedLight,
                                         float equipProgress, float swingProgress, HumanoidArm arm);
}
