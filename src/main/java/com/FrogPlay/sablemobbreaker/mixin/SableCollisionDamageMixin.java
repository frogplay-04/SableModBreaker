package com.FrogPlay.sablemobbreaker.mixin;

import com.FrogPlay.sablemobbreaker.SableMobBreaker;
import com.FrogPlay.sablemobbreaker.block.ModBlocks;
import com.FrogPlay.sablemobbreaker.util.SubLevelDamageHelper;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.lang.reflect.Method;

@Pseudo
@Mixin(targets = "com.sable.collision_damage.SablePreSolverDamage", remap = false)
public abstract class SableCollisionDamageMixin {
    @Inject(method = "destroyBlockFragileLike", at = @At("HEAD"), cancellable = true, remap = false)
    private static void sablemobbreaker$damageSubLevelBlocks(
            ServerLevel level,
            @Coerce Object collisionTarget,
            CallbackInfoReturnable<Boolean> cir) {
        boolean sableTarget = false;
        try {
            Object subLevelValue = invokeAccessor(collisionTarget, "subLevel");
            if (!(subLevelValue instanceof SubLevel subLevel) || subLevel.isRemoved()) return;
            sableTarget = true;

            Object posValue = invokeAccessor(collisionTarget, "blockPos");
            Object stateValue = invokeAccessor(collisionTarget, "state");
            if (!(posValue instanceof BlockPos localPos) || !(stateValue instanceof BlockState targetState)) return;
            if (targetState.isAir()) {
                cir.setReturnValue(false);
                return;
            }

            if (targetState.is(ModBlocks.BROKEN_BLOCK.get())) {
                cir.setReturnValue(true);
                return;
            }

            boolean damaged = SubLevelDamageHelper.damageBlockLocal(level, subLevel, localPos, 5);
            if (!damaged) {
                SableMobBreaker.LOGGER.warn("[SMB] Collision damage was intercepted but HP routing failed for Sable block at {} (sub-level {}). Keeping block intact.",
                        localPos, subLevel.getUniqueId());
            }

            cir.setReturnValue(true);
        } catch (Throwable t) {

            SableMobBreaker.LOGGER.error("[SMB] Sable-Collision Damage compatibility failed: {}", t.toString());
            if (sableTarget) cir.setReturnValue(true);
        }
    }

    private static Object invokeAccessor(Object target, String name) throws Exception {
        if (target == null) return null;
        Method method = target.getClass().getDeclaredMethod(name);
        method.setAccessible(true);
        return method.invoke(target);
    }

}
