package com.FrogPlay.sablemobbreaker.mixin;

import com.FrogPlay.sablemobbreaker.SableMobBreaker;
import com.FrogPlay.sablemobbreaker.block.ModBlocks;
import com.FrogPlay.sablemobbreaker.util.SubLevelDamageHelper;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.lang.reflect.Method;

/** Routes Sable-Collision Damage's deferred ship-block breaks through SMB HP. */
@Pseudo
@Mixin(targets = "com.sable.collision_damage.SablePreSolverDamage", remap = false)
public abstract class SableCollisionDamageMixin {
    private static final String PLUNGER_ENTITY =
            "dev.simulated_team.simulated.content.entities.launched_plunger.LaunchedPlungerEntity";

    @Inject(method = "destroyBlockFragileLike", at = @At("HEAD"), cancellable = true, remap = false)
    private static void sablemobbreaker$damageSubLevelBlocks(
            ServerLevel level,
            @Coerce Object collisionTarget,
            CallbackInfoReturnable<Boolean> cir) {
        try {
            Object subLevelValue = invokeAccessor(collisionTarget, "subLevel");
            if (!(subLevelValue instanceof SubLevel subLevel) || subLevel.isRemoved()) return;

            Object posValue = invokeAccessor(collisionTarget, "blockPos");
            Object stateValue = invokeAccessor(collisionTarget, "state");
            if (!(posValue instanceof BlockPos localPos) || !(stateValue instanceof BlockState targetState)) return;
            if (targetState.isAir()) {
                cir.setReturnValue(false);
                return;
            }
            // Collision damage must never erase the Sable wreck block itself.
            if (targetState.is(ModBlocks.BROKEN_BLOCK.get())) {
                cir.setReturnValue(true);
                return;
            }

            Vec3 worldCenter = subLevel.logicalPose().transformPosition(Vec3.atCenterOf(localPos));
            if (hasNearbyLaunchedPlunger(level, worldCenter)) {
                // The Simulated/Aeronautics plunger is an attachment/anchor, not an impact weapon.
                // Return false so the collision mod skips both block damage and impact slowdown.
                cir.setReturnValue(false);
                return;
            }

            // The collision target belongs to a Sable sub-level. Never fall back to the
            // collision mod's direct destroyBlock call: even if a chunk lookup fails,
            // leaving the block intact is safer than bypassing our HP system.
            boolean damaged = SubLevelDamageHelper.damageBlockExact(level, subLevel, worldCenter, 5);
            if (!damaged) {
                SableMobBreaker.LOGGER.warn("[SMB] Could not route collision damage through HP for Sable block at {} (sub-level {})",
                        localPos, subLevel.getUniqueId());
            }
            cir.setReturnValue(true);
        } catch (Throwable t) {
            SableMobBreaker.LOGGER.warn("[SMB] Sable-Collision Damage compatibility failed: {}", t.toString());
        }
    }

    private static Object invokeAccessor(Object target, String name) throws Exception {
        if (target == null) return null;
        Method method = target.getClass().getDeclaredMethod(name);
        method.setAccessible(true);
        return method.invoke(target);
    }

    private static boolean hasNearbyLaunchedPlunger(ServerLevel level, Vec3 worldCenter) {
        AABB searchBox = new AABB(worldCenter, worldCenter).inflate(1.15D);
        for (Entity entity : level.getEntitiesOfClass(Entity.class, searchBox,
                candidate -> candidate.getClass().getName().equals(PLUNGER_ENTITY))) {
            try {
                Method isPlunged = entity.getClass().getMethod("isPlunged");
                if (Boolean.TRUE.equals(isPlunged.invoke(entity))) return true;
            } catch (Throwable ignored) {
                // The entity class itself is a sufficient identifier for this narrow proximity check.
            }
            if (entity.position().distanceToSqr(worldCenter) <= 1.15D * 1.15D) return true;
        }
        return false;
    }
}
