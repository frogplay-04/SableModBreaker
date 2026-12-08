package com.FrogPlay.sablemobbreaker.mixin;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Pseudo
@Mixin(targets = "dev.simulated_team.simulated.content.entities.launched_plunger.LaunchedPlungerEntity", remap = false)
public abstract class LaunchedPlungerEntityMixin {

    @Redirect(
            method = "onHitBlock",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/phys/BlockHitResult;getLocation()Lnet/minecraft/world/phys/Vec3;",
                    ordinal = 1,
                    remap = true
            ),
            remap = false
    )
    private Vec3 sablemobbreaker$localHitLocationBeforeTransform(BlockHitResult hit) {
        return sablemobbreaker$toSubLevelHitLocation(hit);
    }

    @Redirect(
            method = "onHitBlock",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/phys/BlockHitResult;getLocation()Lnet/minecraft/world/phys/Vec3;",
                    ordinal = 2,
                    remap = true
            ),
            remap = false
    )
    private Vec3 sablemobbreaker$localHitLocationAfterTransform(BlockHitResult hit) {
        return sablemobbreaker$toSubLevelHitLocation(hit);
    }

    private Vec3 sablemobbreaker$toSubLevelHitLocation(BlockHitResult hit) {
        Vec3 worldHit = hit.getLocation();
        try {
            Entity self = (Entity) (Object) this;
            SubLevel subLevel = Sable.HELPER.getContaining(self.level(), worldHit);
            if (subLevel == null || subLevel.isRemoved()) return worldHit;
            return subLevel.logicalPose().transformPositionInverse(worldHit);
        } catch (Throwable ignored) {
            return worldHit;
        }
    }

    @Redirect(
            method = "tick",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/Level;isLoaded(Lnet/minecraft/core/BlockPos;)Z"
            )
    )
    private boolean sablemobbreaker$isPlungedPlotLoaded(Level level, BlockPos storedPos) {
        Entity self = (Entity) (Object) this;
        if (sablemobbreaker$findPlungedPlotState(level, self, storedPos) != null) return true;
        return level.isLoaded(storedPos);
    }

    @Redirect(
            method = "tick",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/Level;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"
            )
    )
    private BlockState sablemobbreaker$readPlungedBlockFromSubLevel(Level level, BlockPos storedPos) {
        Entity self = (Entity) (Object) this;
        BlockState plotState = sablemobbreaker$findPlungedPlotState(level, self, storedPos);
        return plotState != null ? plotState : level.getBlockState(storedPos);
    }

    private static BlockState sablemobbreaker$findPlungedPlotState(Level level, Entity entity, BlockPos storedPos) {
        try {
            SubLevelContainer container = SubLevelContainer.getContainer(level);
            if (container == null) return null;

            Vec3 entityLocal = entity.position();
            BlockState bestState = null;
            double bestDistance = Double.MAX_VALUE;

            for (SubLevel subLevel : container.getAllSubLevels()) {
                if (subLevel == null || subLevel.isRemoved()) continue;

                Vec3 inverseStored = subLevel.logicalPose()
                        .transformPositionInverse(Vec3.atCenterOf(storedPos));
                BlockPos inverseWorldPos = BlockPos.containing(
                        inverseStored.x, inverseStored.y, inverseStored.z);
                BlockPos[] candidates = inverseWorldPos.equals(storedPos)
                        ? new BlockPos[]{storedPos}
                        : new BlockPos[]{storedPos, inverseWorldPos};

                for (BlockPos candidate : candidates) {
                    double distance = entityLocal.distanceToSqr(
                            candidate.getX() + 0.5D,
                            candidate.getY() + 0.5D,
                            candidate.getZ() + 0.5D);

                    if (distance > 2.25D || distance >= bestDistance) continue;

                    ChunkPos chunkPos = new ChunkPos(candidate.getX() >> 4, candidate.getZ() >> 4);
                    if (!container.inBounds(chunkPos)) continue;
                    LevelChunk chunk = container.getChunk(chunkPos);
                    if (chunk == null) continue;

                    bestState = chunk.getBlockState(candidate);
                    bestDistance = distance;
                }
            }
            return bestState;
        } catch (Throwable ignored) {
            return null;
        }
    }
}
