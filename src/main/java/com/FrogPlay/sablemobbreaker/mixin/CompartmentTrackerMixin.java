package com.FrogPlay.sablemobbreaker.mixin;

import com.FrogPlay.sablemobbreaker.util.BlockHealthManager;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

@Pseudo
@Mixin(targets = "com.maxenonyme.createsubmarine.submarine.compartment.CompartmentTracker", remap = false)
public class CompartmentTrackerMixin {

    @Inject(method = "plugs", at = @At("RETURN"), cancellable = true, remap = false)
    private static void sablemobbreaker$addOurPlugs(UUID id,
                                                    CallbackInfoReturnable<Set<BlockPos>> cir) {
        try {
            Set<BlockPos> original = cir.getReturnValue();
            Set<BlockPos> ourDeadBlocks = BlockHealthManager.getDeadBlocks(id);

            if (!ourDeadBlocks.isEmpty()) {
                Set<BlockPos> combined = new HashSet<>(original);
                combined.addAll(ourDeadBlocks);
                cir.setReturnValue(combined);
            }
        } catch (Throwable ignored) {
        }
    }
    @Inject(method = "isBreached", at = @At("HEAD"), cancellable = true, remap = false)
    private static void sablemobbreaker$includeOurBrokenHullBlocks(
            UUID subId,
            @Coerce Object component,
            CallbackInfoReturnable<Boolean> cir) {
        try {
            if (subId == null || component == null) return;
            Object hullValue = component.getClass().getMethod("hull").invoke(component);
            if (!(hullValue instanceof Set<?> hull)) return;
            for (Object value : hull) {
                if (value instanceof BlockPos pos && BlockHealthManager.isDeadAt(subId, pos)) {
                    cir.setReturnValue(true);
                    return;
                }
            }
        } catch (Throwable ignored) {
            // Deep Seas is optional; its own result remains authoritative if APIs change.
        }
    }

}