package com.FrogPlay.sablemobbreaker.mixin;

import com.FrogPlay.sablemobbreaker.block.ModBlocks;
import com.FrogPlay.sablemobbreaker.util.SubLevelDamageHelper;
import dev.ryanhcode.sable.companion.SubLevelAccess;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;
import java.util.UUID;

/**
 * Converts Create Deep Seas' final pressure break into a Sable HP break.
 * This is the deferred callback used by applyPressure, not the player BreakEvent
 * used by Deep Seas when a player deliberately opens a hull block.
 */
@Pseudo
@Mixin(targets = "com.maxenonyme.createsubmarine.submarine.system.SubmarinePressureSystem", remap = false)
public abstract class SubmarinePressureSystemMixin {
    private static final String PRESSURE_BREAK =
            "lambda$applyPressure$4(Ljava/util/Map;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/Level;"
            + "Ljava/util/UUID;Ldev/ryanhcode/sable/companion/SubLevelAccess;Lnet/minecraft/world/level/Level;"
            + "Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;Z"
            + "Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/phys/Vec3;)V";

    private record PressureContext(SubLevel subLevel, ServerLevel serverLevel) {}
    private static final ThreadLocal<PressureContext> CURRENT_PRESSURE = new ThreadLocal<>();

    @Inject(method = PRESSURE_BREAK, at = @At("HEAD"), remap = false)
    private static void sablemobbreaker$capturePressureContext(
            Map<?, ?> crackMap,
            BlockPos localPos,
            Level rootLevel,
            UUID subLevelId,
            SubLevelAccess access,
            Level plotLevel,
            BlockState originalState,
            BlockPos worldPos,
            boolean shouldSink,
            ServerLevel serverLevel,
            Vec3 worldPosition,
            CallbackInfo ci) {
        if (access instanceof SubLevel subLevel && serverLevel != null) {
            CURRENT_PRESSURE.set(new PressureContext(subLevel, serverLevel));
        } else {
            CURRENT_PRESSURE.remove();
        }
    }

    @Redirect(
            method = PRESSURE_BREAK,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;destroyBlock(Lnet/minecraft/core/BlockPos;Z)Z"),
            remap = false)
    private static boolean sablemobbreaker$convertPressureBreak(Level plotLevel, BlockPos localPos, boolean drops) {
        PressureContext context = CURRENT_PRESSURE.get();
        if (context == null || context.subLevel() == null || context.subLevel().isRemoved()) {
            return plotLevel.destroyBlock(localPos, drops);
        }

        try {
            BlockState state = plotLevel.getBlockState(localPos);
            // Do not let a second pressure callback erase an already-created Sable wreck block.
            if (state.is(ModBlocks.BROKEN_BLOCK.get())) return true;

            Vec3 worldCenter = context.subLevel().logicalPose().transformPosition(Vec3.atCenterOf(localPos));
            boolean handled = SubLevelDamageHelper.damageBlockExact(
                    context.serverLevel(), context.subLevel(), worldCenter, Integer.MAX_VALUE);
            if (!handled) {
                // A Sable pressure event must not bypass HP by falling back to Deep Seas'
                // immediate block deletion. Keep the block intact and leave a diagnostic.
                com.FrogPlay.sablemobbreaker.SableMobBreaker.LOGGER.warn(
                        "[SMB] Could not convert Deep Seas pressure break at {} in sub-level {}",
                        localPos, context.subLevel().getUniqueId());
            }
            return true;
        } finally {
            CURRENT_PRESSURE.remove();
        }
    }

    @Inject(method = PRESSURE_BREAK, at = @At("RETURN"), remap = false)
    private static void sablemobbreaker$clearPressureContext(
            Map<?, ?> crackMap,
            BlockPos localPos,
            Level rootLevel,
            UUID subLevelId,
            SubLevelAccess access,
            Level plotLevel,
            BlockState originalState,
            BlockPos worldPos,
            boolean shouldSink,
            ServerLevel serverLevel,
            Vec3 worldPosition,
            CallbackInfo ci) {
        CURRENT_PRESSURE.remove();
    }
}
