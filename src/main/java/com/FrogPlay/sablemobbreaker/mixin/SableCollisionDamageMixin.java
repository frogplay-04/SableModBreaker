package com.FrogPlay.sablemobbreaker.mixin;

import com.FrogPlay.sablemobbreaker.SableMobBreaker;
import com.FrogPlay.sablemobbreaker.block.ModBlocks;
import com.FrogPlay.sablemobbreaker.util.SubLevelDamageHelper;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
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

            Vec3 worldCenter = subLevel.logicalPose().transformPosition(Vec3.atCenterOf(localPos));
            if (hasNearbyLaunchedPlunger(level, worldCenter)) {
                cir.setReturnValue(false);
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

    private static boolean isPlungerProjectile(Entity entity) {
        if (entity == null) return false;
        if (entity.getClass().getName().equals(PLUNGER_ENTITY)) return true;
        try {
            ResourceLocation id = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
            return id != null && id.getNamespace().equals("simulated")
                    && (id.getPath().equals("plunger")
                    || id.getPath().equals("launched_plunger")
                    || id.getPath().equals("plunger_launcher"));
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean hasNearbyLaunchedPlunger(ServerLevel level, Vec3 worldCenter) {
        AABB searchBox = new AABB(worldCenter, worldCenter).inflate(1.15D);
        for (Entity entity : level.getEntitiesOfClass(Entity.class, searchBox,
                SableCollisionDamageMixin::isPlungerProjectile)) {
            try {
                Method isPlunged = entity.getClass().getMethod("isPlunged");
                if (Boolean.TRUE.equals(isPlunged.invoke(entity))) return true;
            } catch (Throwable ignored) {
            }
            if (entity.position().distanceToSqr(worldCenter) <= 1.15D * 1.15D) return true;
        }
        return false;
    }
}
