package com.FrogPlay.sablemobbreaker.util;

import com.FrogPlay.sablemobbreaker.SableMobBreaker;
import com.FrogPlay.sablemobbreaker.block.ModBlocks;
import com.FrogPlay.sablemobbreaker.block.BrokenBlockEntity;
import com.FrogPlay.sablemobbreaker.network.BlockHealthSyncPacket;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.plot.PlotChunkHolder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.ryanhcode.sable.companion.math.BoundingBox3dc;

import java.util.ArrayList;
import java.util.List;

public class SubLevelDamageHelper {

    private static final String RAGDOLL_NAMESPACE = "sable_player_ragdoll";

    private record DamagePart(BlockPos pos, BlockState state) {}
    private record DamageGroup(BlockPos hpPos, BlockState hpState, BlockEntity hpEntity,
                               List<DamagePart> parts) {}

    /**
     * Resolve vanilla two-half blocks (doors and tall blocks) to one shared HP
     * entry. Both halves remain separate world states, but damage is stored on
     * the lower half and is mirrored to both render positions.
     */
    private static DamageGroup resolveDamageGroup(LevelChunk chunk, BlockPos targetPos, BlockState targetState) {
        if (targetState.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)) {
            DoubleBlockHalf half = targetState.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF);
            BlockPos otherPos = half == DoubleBlockHalf.LOWER ? targetPos.above() : targetPos.below();
            BlockState otherState = chunk.getBlockState(otherPos);
            if (otherState.getBlock() == targetState.getBlock()
                    && otherState.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)
                    && otherState.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) != half) {
                BlockPos lowerPos = half == DoubleBlockHalf.LOWER ? targetPos.immutable() : otherPos.immutable();
                BlockState lowerState = chunk.getBlockState(lowerPos);
                BlockEntity lowerEntity = chunk.getBlockEntity(lowerPos);
                List<DamagePart> parts = new ArrayList<>(2);
                if (half == DoubleBlockHalf.LOWER) {
                    parts.add(new DamagePart(targetPos.immutable(), targetState));
                    parts.add(new DamagePart(otherPos.immutable(), otherState));
                } else {
                    parts.add(new DamagePart(otherPos.immutable(), otherState));
                    parts.add(new DamagePart(targetPos.immutable(), targetState));
                }
                return new DamageGroup(lowerPos, lowerState, lowerEntity, List.copyOf(parts));
            }
        }
        BlockEntity blockEntity = chunk.getBlockEntity(targetPos);
        return new DamageGroup(targetPos.immutable(), targetState, blockEntity,
                List.of(new DamagePart(targetPos.immutable(), targetState)));
    }

    private static CompoundTag saveBlockEntity(Level level, BlockEntity blockEntity) {
        if (blockEntity == null) return null;
        try {
            return blockEntity.saveWithFullMetadata(level.registryAccess());
        } catch (Throwable t) {
            SableMobBreaker.LOGGER.error("[SMB] Failed to save NBT for multiblock part: {}", t.toString());
            return null;
        }
    }

    private static void replacePartWithBroken(ServerLevel serverLevel, LevelChunk chunk, PlotChunkHolder holder,
                                               SubLevel subLevel, java.util.UUID subLevelId,
                                               DamagePart part, BlockState brokenState) {
        BlockPos pos = part.pos();
        BlockState current = chunk.getBlockState(pos);
        if (current.isAir() || current.is(ModBlocks.BROKEN_BLOCK.get())) return;

        BlockEntity blockEntity = chunk.getBlockEntity(pos);
        CompoundTag savedNbt = saveBlockEntity(serverLevel, blockEntity);
        BlockHealthManager.saveDestroyedBlock(subLevelId, pos.getX(), pos.getY(), pos.getZ(), current, savedNbt);
        try { chunk.removeBlockEntity(pos); } catch (Throwable ignored) {}

        holder.handleBlockChange(pos.getX(), pos.getY(), pos.getZ(), current, brokenState);
        LevelChunkSection[] sections = chunk.getSections();
        int sectionIndex = chunk.getSectionIndex(pos.getY());
        if (sectionIndex < 0 || sectionIndex >= sections.length || sections[sectionIndex] == null) {
            throw new IllegalStateException("No plot section for multiblock part " + pos);
        }
        sections[sectionIndex].setBlockState(pos.getX() & 15, pos.getY() & 15, pos.getZ() & 15, brokenState);
        BrokenBlockEntity brokenBe = new BrokenBlockEntity(pos.immutable(), brokenState);
        brokenBe.setOriginalState(current);
        brokenBe.setOriginalNbt(savedNbt);
        chunk.setBlockEntity(brokenBe);
        brokenBe.setChanged();
        chunk.setUnsaved(true);
        holder.blockChanged(pos);

        Vec3 worldCenter = subLevel.logicalPose().transformPosition(Vec3.atCenterOf(pos));
        BlockPos worldBlockPos = BlockPos.containing(worldCenter);
        RecentBreakTracker.record(serverLevel, worldBlockPos);
    }

    public static boolean damageBlock(Level level, SubLevel subLevel, Vec3 worldPos, int amount) {
        if (level.isClientSide()) return false;
        return damageSingleBlock(level, subLevel, worldPos, amount, false);
    }

    public static boolean damageBlockExact(Level level, SubLevel subLevel, Vec3 worldPos, int amount) {
        if (level.isClientSide()) return false;
        return damageSingleBlock(level, subLevel, worldPos, amount, true, null);
    }

    /**
     * Damages a block using its already-resolved Sable plot coordinate.
     * Collision callbacks provide this local position directly; avoiding a
     * world->local floating-point round trip prevents adjacent-block selection.
     */
    public static boolean damageBlockLocal(Level level, SubLevel subLevel, BlockPos localBlockPos, int amount) {
        if (level.isClientSide() || localBlockPos == null) return false;
        if (subLevel == null || subLevel.isRemoved()) return false;
        Vec3 worldCenter = subLevel.logicalPose().transformPosition(Vec3.atCenterOf(localBlockPos));
        return damageSingleBlock(level, subLevel, worldCenter, amount, true, localBlockPos.immutable());
    }

    private static boolean damageSingleBlock(Level level, SubLevel subLevel, Vec3 worldPos, int amount, boolean exact) {
        return damageSingleBlock(level, subLevel, worldPos, amount, exact, null);
    }

    private static boolean damageSingleBlock(Level level, SubLevel subLevel, Vec3 worldPos, int amount,
                                             boolean exact, BlockPos forcedLocalPos) {
        try {
            if (subLevel == null || subLevel.isRemoved()) return false;
            if (!(level instanceof ServerLevel serverLevel)) return false;

            Vec3 localPos = forcedLocalPos == null
                    ? subLevel.logicalPose().transformPositionInverse(worldPos)
                    : Vec3.atCenterOf(forcedLocalPos);
            // Exact hits are supplied from a transformed block center. Floating-point
            // inverse transforms can return e.g. 12.499999999 instead of 12.5;
            // BlockPos.containing would then select the neighbouring block. Nudge
            // exact center samples inward before converting to block coordinates.
            if (exact) {
                localPos = localPos.add(1.0E-4D, 1.0E-4D, 1.0E-4D);
            }
            BlockPos centerPos = BlockPos.containing(localPos.x, localPos.y, localPos.z);
            int chunkY = centerPos.getY();
            if (chunkY < level.getMinBuildHeight() || chunkY >= level.getMaxBuildHeight()) return false;

            SubLevelContainer container = SubLevelContainer.getContainer(level);
            if (container == null) return false;

            ChunkPos plotGridChunkPos = new ChunkPos(centerPos.getX() >> 4, centerPos.getZ() >> 4);
            if (!container.inBounds(plotGridChunkPos)) return false;

            LevelChunk chunk = container.getChunk(plotGridChunkPos);
            PlotChunkHolder holder = container.getChunkHolder(plotGridChunkPos);
            if (chunk == null || holder == null) return false;

            java.util.UUID id = subLevel.getUniqueId();

            BlockPos targetBlock = null;

            if (exact) {
                targetBlock = centerPos;
            } else {
                double closestDist = Double.MAX_VALUE;
                int cx = centerPos.getX() >> 4;
                int cz = centerPos.getZ() >> 4;
                for (int dx = -2; dx <= 2; dx++) {
                    for (int dy = -2; dy <= 2; dy++) {
                        for (int dz = -2; dz <= 2; dz++) {
                            BlockPos p = centerPos.offset(dx, dy, dz);
                            if ((p.getX() >> 4) != cx || (p.getZ() >> 4) != cz) continue;
                            BlockState state = chunk.getBlockState(p);
                            if (!state.isAir()
                                    && !state.is(ModBlocks.BROKEN_BLOCK.get())
                                    && !isIgnoredBlock(state)) {
                                double dist = localPos.distanceToSqr(p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5);
                                if (dist < closestDist) {
                                    closestDist = dist;
                                    targetBlock = p;
                                }
                            }
                        }
                    }
                }
            }

            if (targetBlock == null) {
                if (exact) BlockHealthManager.reset(id, centerPos.getX(), centerPos.getY(), centerPos.getZ());
                return false;
            }

            BlockState hitState = chunk.getBlockState(targetBlock);
            if (isIgnoredBlock(hitState) || hitState.isAir() || hitState.is(ModBlocks.BROKEN_BLOCK.get())) {
                return false;
            }

            DamageGroup damageGroup = resolveDamageGroup(chunk, targetBlock, hitState);
            BlockPos hpPos = damageGroup.hpPos();
            BlockState oldState = damageGroup.hpState();
            BlockEntity be = damageGroup.hpEntity();
            if (oldState.isAir() || oldState.is(ModBlocks.BROKEN_BLOCK.get())) return false;

            int maxHp = BlockHealthManager.getMaxHp(oldState, be);
            int oldHp = BlockHealthManager.getHp(id, hpPos.getX(), hpPos.getY(), hpPos.getZ(), oldState, be);
            // Migrate any pre-shared-HP damage already recorded against the other
            // half: the weaker half determines the new shared pool.
            for (DamagePart part : damageGroup.parts()) {
                if (part.pos().equals(hpPos)) continue;
                int legacyHp = BlockHealthManager.getHp(id, part.pos().getX(), part.pos().getY(),
                        part.pos().getZ(), part.state(), chunk.getBlockEntity(part.pos()));
                oldHp = Math.min(oldHp, legacyHp);
                BlockHealthManager.reset(id, part.pos().getX(), part.pos().getY(), part.pos().getZ());
            }
            BlockHealthManager.setHp(id, hpPos.getX(), hpPos.getY(), hpPos.getZ(), oldHp);
            if (oldHp <= 0) return false;
            int newHp = BlockHealthManager.damage(id, hpPos.getX(), hpPos.getY(), hpPos.getZ(), oldState, amount, be);

            Vec3 hitWorldCenter = subLevel.logicalPose().transformPosition(Vec3.atCenterOf(targetBlock));
            BlockPos worldBlockPos = BlockPos.containing(hitWorldCenter);

            if (newHp <= 0) {
                try {
                    // A door/tall multiblock is one damage unit: save every original
                    // half and replace all halves in the same update, never leave a
                    // floating top half or a still-solid lower half behind.
                    for (DamagePart part : damageGroup.parts()) {
                        BlockState recheck = chunk.getBlockState(part.pos());
                        if (recheck.getBlock() != part.state().getBlock()) {
                            throw new IllegalStateException("Multiblock part changed during damage at " + part.pos());
                        }
                    }
                    BlockState brokenState = ModBlocks.BROKEN_BLOCK.get().defaultBlockState();
                    for (DamagePart part : damageGroup.parts()) {
                        replacePartWithBroken(serverLevel, chunk, holder, subLevel, id, part, brokenState);
                    }
                    BlockHealthManager.setHp(id, hpPos.getX(), hpPos.getY(), hpPos.getZ(), 0);
                } catch (Throwable t) {
                    SableMobBreaker.LOGGER.error("[SMB] Multiblock destruction failed at {}: {}", targetBlock, t.toString());
                }
            }

            if (newHp != oldHp || newHp <= 0) {
                for (DamagePart part : damageGroup.parts()) {
                    BlockHealthSyncPacket packet = new BlockHealthSyncPacket(id,
                            part.pos().getX(), part.pos().getY(), part.pos().getZ(), newHp, maxHp);
                    // Send the same shared HP value for each physical half so both
                    // blocks draw the same vanilla damage-stage overlay on every client.
                    for (ServerPlayer player : serverLevel.players()) {
                        PacketDistributor.sendToPlayer(player, packet);
                    }
                }
            }

            SoundType sound = oldState.getSoundType(level, targetBlock, null);
            if (newHp > 0) {
                level.playSound(null, worldPos.x, worldPos.y, worldPos.z, sound.getHitSound(), SoundSource.BLOCKS, (sound.getVolume() + 1.0F) / 2.0F, sound.getPitch() * 0.8F);
            } else {
                level.playSound(null, worldPos.x, worldPos.y, worldPos.z, sound.getBreakSound(), SoundSource.BLOCKS, (sound.getVolume() + 1.0F) / 2.0F, sound.getPitch() * 0.8F);
            }
            return true;
        } catch (Throwable t) {
            SableMobBreaker.LOGGER.error("[SMB] damageSingleBlock crashed: {}", t.toString());
            return false;
        }
    }

    public static boolean isBlockDead(Level level, SubLevel subLevel, Vec3 worldPos) {
        try {
            if (subLevel == null || subLevel.isRemoved()) return true;
            Vec3 localPos = subLevel.logicalPose().transformPositionInverse(worldPos);
            // This method receives an arbitrary world hit position, not an exact
            // transformed block-center sample. Do not apply the exact-hit nudge here.
            BlockPos centerPos = BlockPos.containing(localPos.x, localPos.y, localPos.z);
            SubLevelContainer container = SubLevelContainer.getContainer(level);
            if (container == null) return true;
            ChunkPos plotGridChunkPos = new ChunkPos(centerPos.getX() >> 4, centerPos.getZ() >> 4);
            if (!container.inBounds(plotGridChunkPos)) return true;
            LevelChunk chunk = container.getChunk(plotGridChunkPos);
            if (chunk == null) return true;

            BlockState state = chunk.getBlockState(centerPos);
            java.util.UUID id = subLevel.getUniqueId();

            if (state.isAir() || state.is(ModBlocks.BROKEN_BLOCK.get()) || isIgnoredBlock(state)) {
                BlockHealthManager.reset(id, centerPos.getX(), centerPos.getY(), centerPos.getZ());
                return true;
            }

            DamageGroup group = resolveDamageGroup(chunk, centerPos, state);
            BlockPos hpPos = group.hpPos();
            BlockState hpState = group.hpState();
            int hp = BlockHealthManager.getHp(id, hpPos.getX(), hpPos.getY(), hpPos.getZ(),
                    hpState, group.hpEntity());
            return hp <= 0;
        } catch (Throwable t) {
            return true;
        }
    }

    public static boolean isIgnoredBlock(BlockState state) {
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        if (id.getNamespace().equals(RAGDOLL_NAMESPACE)) {
            String path = id.getPath();
            return path.equals("mob_ragdoll_part") || path.equals("ragdoll_part") || path.equals("ragdoll_seat");
        }
        return false;
    }
    public static boolean isRagdoll(SubLevel subLevel) {
        if (subLevel == null || subLevel.isRemoved()) {
            return false;
        }

        try {
            var server = net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer();
            if (server == null) {
                return false;
            }

            BoundingBox3dc worldBox = subLevel.boundingBox();

            double minX = Double.POSITIVE_INFINITY;
            double minY = Double.POSITIVE_INFINITY;
            double minZ = Double.POSITIVE_INFINITY;
            double maxX = Double.NEGATIVE_INFINITY;
            double maxY = Double.NEGATIVE_INFINITY;
            double maxZ = Double.NEGATIVE_INFINITY;

            for (int ix = 0; ix <= 1; ix++) {
                for (int iy = 0; iy <= 1; iy++) {
                    for (int iz = 0; iz <= 1; iz++) {
                        Vec3 corner = new Vec3(
                                ix == 0 ? worldBox.minX() : worldBox.maxX(),
                                iy == 0 ? worldBox.minY() : worldBox.maxY(),
                                iz == 0 ? worldBox.minZ() : worldBox.maxZ()
                        );

                        Vec3 localCorner = subLevel.logicalPose().transformPositionInverse(corner);

                        minX = Math.min(minX, localCorner.x);
                        minY = Math.min(minY, localCorner.y);
                        minZ = Math.min(minZ, localCorner.z);
                        maxX = Math.max(maxX, localCorner.x);
                        maxY = Math.max(maxY, localCorner.y);
                        maxZ = Math.max(maxZ, localCorner.z);
                    }
                }
            }

            int minBlockX = (int) Math.floor(minX);
            int minBlockY = (int) Math.floor(minY);
            int minBlockZ = (int) Math.floor(minZ);
            int maxBlockX = (int) Math.floor(maxX);
            int maxBlockY = (int) Math.floor(maxY);
            int maxBlockZ = (int) Math.floor(maxZ);

            int minChunkX = minBlockX >> 4;
            int maxChunkX = maxBlockX >> 4;
            int minChunkZ = minBlockZ >> 4;
            int maxChunkZ = maxBlockZ >> 4;

            if ((maxChunkX - minChunkX) > 1 || (maxChunkZ - minChunkZ) > 1) {
                return false;
            }

            for (ServerLevel serverLevel : server.getAllLevels()) {
                boolean foundAnyBlock = false;
                boolean foundRagdollBlock = false;
                SubLevelContainer container = SubLevelContainer.getContainer(serverLevel);
                if (container == null) {
                    continue;
                }

                int scanMinY = Math.max(serverLevel.getMinBuildHeight(), minBlockY);
                int scanMaxY = Math.min(serverLevel.getMaxBuildHeight() - 1, maxBlockY);
                if (scanMinY > scanMaxY) {
                    continue;
                }

                for (int cx = minChunkX; cx <= maxChunkX; cx++) {
                    for (int cz = minChunkZ; cz <= maxChunkZ; cz++) {
                        ChunkPos chunkPos = new ChunkPos(cx, cz);
                        if (!container.inBounds(chunkPos)) {
                            continue;
                        }

                        LevelChunk chunk = container.getChunk(chunkPos);
                        if (chunk == null) {
                            continue;
                        }

                        int fromX = Math.max(minBlockX, cx << 4);
                        int toX = Math.min(maxBlockX, (cx << 4) + 15);
                        int fromZ = Math.max(minBlockZ, cz << 4);
                        int toZ = Math.min(maxBlockZ, (cz << 4) + 15);

                        for (int x = fromX; x <= toX; x++) {
                            for (int z = fromZ; z <= toZ; z++) {
                                for (int y = scanMinY; y <= scanMaxY; y++) {
                                    BlockState state = chunk.getBlockState(new BlockPos(x, y, z));
                                    if (state.isAir()) {
                                        continue;
                                    }

                                    foundAnyBlock = true;
                                    ResourceLocation blockId = BuiltInRegistries.BLOCK.getKey(state.getBlock());

                                    if (RAGDOLL_NAMESPACE.equals(blockId.getNamespace())) {
                                        foundRagdollBlock = true;
                                    } else {
                                        return false;
                                    }
                                }
                            }
                        }
                    }
                }

                if (foundAnyBlock) {
                    return foundRagdollBlock;
                }
            }

            return false;
        } catch (RuntimeException exception) {
            SableMobBreaker.LOGGER.warn("[SMB] Failed to determine ragdoll SubLevel", exception);
            return false;
        }
    }

    public static final class RecentBreakTracker {
        private static final int TTL_TICKS = 40;
        private static final java.util.Map<ResourceLocation, java.util.Map<BlockPos, Long>> RECENT = new java.util.concurrent.ConcurrentHashMap<>();

        private RecentBreakTracker() {}

        public static void record(ServerLevel level, BlockPos pos) {
            RECENT.computeIfAbsent(level.dimension().location(), k -> new java.util.concurrent.ConcurrentHashMap<>()).put(pos.immutable(), level.getGameTime());
        }

        public static boolean isRecentlyBroken(Level level, BlockPos itemPos, double radius) {
            var map = RECENT.get(level.dimension().location());
            if (map == null || map.isEmpty()) return false;
            long now = level.getGameTime();
            map.entrySet().removeIf(e -> now - e.getValue() > TTL_TICKS);
            if (map.isEmpty()) return false;
            for (BlockPos broken : map.keySet()) {
                if (broken.closerThan(itemPos, radius)) return true;
            }
            return false;
        }
    }
}