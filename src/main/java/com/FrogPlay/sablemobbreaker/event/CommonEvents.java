package com.FrogPlay.sablemobbreaker.event;

import com.FrogPlay.sablemobbreaker.SableMobBreaker;
import com.FrogPlay.sablemobbreaker.goal.*;
import com.FrogPlay.sablemobbreaker.util.SubLevelDamageHelper;
import com.FrogPlay.sablemobbreaker.util.WeaponClassifier;

import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3dc;
import dev.ryanhcode.sable.sublevel.SubLevel;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

import java.util.Set;

@EventBusSubscriber(modid = SableMobBreaker.MOD_ID)
public class CommonEvents {

    private static final Set<ResourceLocation> FORCED_ATTACKERS = Set.of(
    );

    @SubscribeEvent
    public static void onEntityJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide()) return;
        if (event.getEntity() instanceof Mob mob) attachMobGoals(mob);
    }

    private static void attachMobGoals(Mob mob) {
        boolean isMonster = mob.getType().getCategory() == MobCategory.MONSTER;
        boolean isForced = FORCED_ATTACKERS.contains(BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()));
        boolean hasRangedWeapon = WeaponClassifier.isHoldingRangedWeapon(mob);
        boolean scorchedGuns = WeaponClassifier.isHoldingScorchedGunsWeapon(mob);
        if (scorchedGuns) {
            // A skeleton's vanilla BowAttackGoal calls performRangedAttack(), which
            // creates AbstractArrow. That is invalid for a SCguns firearm and
            // caused the reported "Invalid weapon firing an arrow" crash.
            removeVanillaRangedGoals(mob);
        }
        boolean naturalShooter = WeaponClassifier.isNaturalShooter(mob);
        if (!isMonster && !isForced && !hasRangedWeapon && !naturalShooter) return;

        SubLevelTargetGoal targetGoal = null;
        for (var wrapped : mob.targetSelector.getAvailableGoals()) {
            if (wrapped.getGoal() instanceof SubLevelTargetGoal existing) {
                targetGoal = existing;
                break;
            }
        }
        if (targetGoal == null) {
            targetGoal = new SubLevelTargetGoal(mob, 24.0D);
            mob.targetSelector.addGoal(3, targetGoal);
        }

        boolean isBig = mob.getBbWidth() > 3.0F || mob.getBbHeight() > 3.0F;
        if (isBig && !hasGoal(mob, RamSubLevelGoal.class)) {
            mob.goalSelector.addGoal(2, new RamSubLevelGoal(mob, targetGoal));
        }
        if (WeaponClassifier.isRanged(mob) && !hasGoal(mob, SubLevelRangedAttackGoal.class)) {
            mob.goalSelector.addGoal(2, new SubLevelRangedAttackGoal(mob, 24.0D, 16.0D, 20));
        }
        if (!hasGoal(mob, MeleeAttackSubLevelGoal.class)) {
            mob.goalSelector.addGoal(3, new MeleeAttackSubLevelGoal(mob, 1.0D, targetGoal));
        }
    }

    private static void removeVanillaRangedGoals(Mob mob) {
        for (var wrapped : java.util.List.copyOf(mob.goalSelector.getAvailableGoals())) {
            String name = wrapped.getGoal().getClass().getName();
            if (name.equals("net.minecraft.world.entity.ai.goal.BowAttackGoal")
                    || name.equals("net.minecraft.world.entity.ai.goal.CrossbowAttackGoal")
                    || name.equals("net.minecraft.world.entity.ai.goal.RangedAttackGoal")) {
                mob.goalSelector.removeGoal(wrapped.getGoal());
            }
        }
    }

    private static boolean hasGoal(Mob mob, Class<? extends net.minecraft.world.entity.ai.goal.Goal> goalClass) {
        return mob.goalSelector.getAvailableGoals().stream()
                .anyMatch(wrapped -> goalClass.isInstance(wrapped.getGoal()));
    }

    @SubscribeEvent
    public static void onEntityTick(EntityTickEvent.Pre event) {
        if (event.getEntity().level().isClientSide()) return;
        Entity entity = event.getEntity();
        if (entity instanceof Mob mob && mob.tickCount % 20 == 0) {
            attachMobGoals(mob);
        }
        // Simulated's launched plunger is a sticky anchor, not a damage projectile.
        // It extends ThrowableProjectile, so it must be filtered before the generic
        // projectile handler (which otherwise damages the ship and discards it).
        if (isNonDamagingProjectile(entity)) return;
        if (entity instanceof Projectile projectile) {
            handleVanillaProjectile(projectile);
            return;
        }
        if (entity.getClass().getName().equals("top.ribs.scguns.entity.projectile.ProjectileEntity")
                || entity.getClass().getName().startsWith("top.ribs.scguns.entity.projectile.")) {
            handleScgunsProjectile(entity);
        }
    }


    private static boolean isNonDamagingProjectile(Entity entity) {
        if (entity == null) return false;
        String className = entity.getClass().getName();
        if (className.equals("dev.simulated_team.simulated.content.entities.launched_plunger.LaunchedPlungerEntity")) {
            return true;
        }
        ResourceLocation id = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
        return id != null && id.getNamespace().equals("simulated")
                && (id.getPath().equals("launched_plunger") || id.getPath().equals("plunger"));
    }

    private static void handleVanillaProjectile(Projectile projectile) {
        Level level = projectile.level();
        Vec3 currentPos = projectile.position();
        Vec3 movement = projectile.getDeltaMovement();
        AABB projectileBox = projectile.getBoundingBox().expandTowards(movement.x, movement.y, movement.z);
        if (damageAlongSubLevels(projectile, level, currentPos, movement, projectileBox, calculateProjectileDamage(projectile))) {
            projectile.discard();
        }
    }

    private static void handleScgunsProjectile(Entity projectile) {
        try {
            Object rawDamage = projectile.getClass().getMethod("getDamage").invoke(projectile);
            float baseDamage = rawDamage instanceof Number number ? number.floatValue() : 0.0F;
            if (baseDamage <= 0.0F) return;
            Level level = projectile.level();
            Vec3 currentPos = projectile.position();
            Vec3 movement = projectile.getDeltaMovement();
            double speedFactor = Math.max(0.5D, Math.min(3.0D, movement.length() * 2.0D));
            int damage = Math.max(1, Math.round(baseDamage * (float) speedFactor));
            AABB projectileBox = projectile.getBoundingBox().expandTowards(movement.x, movement.y, movement.z);
            boolean hit = damageAlongSubLevels(projectile, level, currentPos, movement, projectileBox, damage);
            if (hit) projectile.discard();
        } catch (ReflectiveOperationException ignored) {
        }
    }

    private static boolean damageAlongSubLevels(Entity projectile, Level level, Vec3 currentPos,
                                                Vec3 movement, AABB projectileBox, int damage) {
        if (damage <= 0) return false;
        SubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) return false;

        for (SubLevel subLevel : container.getAllSubLevels()) {
            if (subLevel.isRemoved() || SubLevelDamageHelper.isRagdoll(subLevel)) continue;
            BoundingBox3dc box = subLevel.boundingBox();
            AABB slBox = new AABB(box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ());
            if (!projectileBox.intersects(slBox)) continue;

            Vec3 hitPos = currentPos;
            boolean hit = false;
            double distance = movement.length();
            if (distance > 0.0D) {
                Vec3 step = movement.normalize().scale(0.1D);
                for (double travelled = 0.0D; travelled <= distance; travelled += 0.1D) {
                    Vec3 sample = currentPos.add(step.scale(travelled / 0.1D));
                    if (SubLevelDamageHelper.damageBlock(level, subLevel, sample, damage)) {
                        hit = true;
                        hitPos = sample;
                        break;
                    }
                }
            } else {
                hit = SubLevelDamageHelper.damageBlock(level, subLevel, currentPos, damage);
            }
            if (hit) {
                if (level instanceof ServerLevel serverLevel) {
                    serverLevel.sendParticles(ParticleTypes.CRIT, hitPos.x, hitPos.y, hitPos.z,
                            8, 0.1, 0.1, 0.1, 0.2);
                }
                return true;
            }
        }
        return false;
    }

    private static int calculateProjectileDamage(Projectile projectile) {
        float base = getBaseDamage(projectile);
        if (base <= 0) return 0;
        double w = projectile.getBbWidth();
        double h = projectile.getBbHeight();
        double volume = w * w * h;
        float sizeFactor = (float) Math.max(0.5, Math.min(4.0, volume * 8.0));
        double speed = projectile.getDeltaMovement().length();
        float speedFactor = (float) Math.max(0.5, Math.min(3.0, speed * 2.0));
        return Math.round(base * sizeFactor * speedFactor);
    }

    private static float getBaseDamage(Projectile projectile) {
        ResourceLocation id = BuiltInRegistries.ENTITY_TYPE.getKey(projectile.getType());
        String namespace = id.getNamespace();

        if (namespace.equals("scguns")) return 5.0F;
        if (namespace.equals("createbigcannons")) return 20.0F;

        if (projectile instanceof net.minecraft.world.entity.projectile.ThrownTrident) return 4.0F;
        if (projectile instanceof net.minecraft.world.entity.projectile.AbstractArrow) return 2.0F;

        if (projectile instanceof net.minecraft.world.entity.projectile.AbstractHurtingProjectile) return 6.0F;
        if (projectile instanceof net.minecraft.world.entity.projectile.Snowball) return 1.0F;

        return 3.0F;
    }
}