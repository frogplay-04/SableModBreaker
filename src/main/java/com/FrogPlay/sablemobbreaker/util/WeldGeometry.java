package com.FrogPlay.sablemobbreaker.util;

import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.world.phys.shapes.CollisionContext;

import java.util.ArrayDeque;
import java.util.LinkedHashSet;
import java.util.Set;
public final class WeldGeometry {
    public static final int MAX_BLOCKS = 1024;
    private WeldGeometry() {}

    public static boolean isEligible(BlockState state) {
        if (state == null) return false;
        // Use tags rather than vanilla class checks so modded metal doors/hatches
        // on Sable plots are eligible even when they use their own block classes.
        boolean doubleDoorState = state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)
                && state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)
                && state.hasProperty(BlockStateProperties.OPEN);
        boolean door = state.is(BlockTags.DOORS) || state.getBlock() instanceof DoorBlock || doubleDoorState;
        if (door) return !state.is(BlockTags.WOODEN_DOORS);
        boolean trapdoor = state.is(BlockTags.TRAPDOORS) || state.getBlock() instanceof TrapDoorBlock;
        if (trapdoor) return !state.is(BlockTags.WOODEN_TRAPDOORS);
        return false;
    }

    public static Set<BlockPos> findAssembly(Level level, BlockPos start) {
        return findAssembly(level, null, start);
    }

    public static Set<BlockPos> findAssembly(Level level, SubLevel subLevel, BlockPos start) {
        BlockPos origin = start.immutable();
        BlockState first = getBlockState(level, subLevel, origin);
        if (!isEligible(first)) return Set.of();

        // A door is one logical assembly consisting of its lower and upper state.
        // Do not flood-fill into a neighbouring door or into an adjacent row of
        // trapdoors: each hatch is its own weld/unweld target.
        if (first.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)) {
            DoubleBlockHalf half = first.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF);
            BlockPos otherPos = half == DoubleBlockHalf.LOWER ? origin.above() : origin.below();
            BlockState other = getBlockState(level, subLevel, otherPos);
            if (other.getBlock() == first.getBlock()
                    && other.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)
                    && other.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) != half) {
                return Set.of(origin, otherPos.immutable());
            }
        }
        return Set.of(origin);
    }

    public static BlockState getBlockState(Level level, SubLevel subLevel, BlockPos pos) {
        if (subLevel == null) return level.getBlockState(pos);
        SubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) return net.minecraft.world.level.block.Blocks.AIR.defaultBlockState();
        ChunkPos chunkPos = new ChunkPos(pos.getX() >> 4, pos.getZ() >> 4);
        if (!container.inBounds(chunkPos)) return net.minecraft.world.level.block.Blocks.AIR.defaultBlockState();
        LevelChunk chunk = container.getChunk(chunkPos);
        return chunk == null ? net.minecraft.world.level.block.Blocks.AIR.defaultBlockState()
                : chunk.getBlockState(pos);
    }

    private static final BlockPos[] DIRECTIONS = {
            new BlockPos(1, 0, 0), new BlockPos(-1, 0, 0),
            new BlockPos(0, 1, 0), new BlockPos(0, -1, 0),
            new BlockPos(0, 0, 1), new BlockPos(0, 0, -1)
    };
    public static Vec3[][] visibleFaceEdges(AABB b, Vec3 eye) {
        double sx = b.getXsize(), sy = b.getYsize(), sz = b.getZsize();
        int axis = sx <= sy && sx <= sz ? 0 : (sy <= sx && sy <= sz ? 1 : 2);
        Vec3 center = new Vec3((b.minX + b.maxX) * 0.5, (b.minY + b.maxY) * 0.5,
                (b.minZ + b.maxZ) * 0.5);
        boolean positive = axis == 0 ? eye.x >= center.x : axis == 1 ? eye.y >= center.y : eye.z >= center.z;
        return faceEdges(b, axis, positive);
    }

    /** Build the outline on the exact face returned by the block raycast. */
    public static Vec3[][] visibleFaceEdges(AABB b, net.minecraft.core.Direction face) {
        int axis = switch (face.getAxis()) {
            case X -> 0;
            case Y -> 1;
            case Z -> 2;
        };
        return faceEdges(b, axis, face.getAxisDirection() == net.minecraft.core.Direction.AxisDirection.POSITIVE);
    }

    private static Vec3[][] faceEdges(AABB b, int axis, boolean positive) {
        double plane = axis == 0 ? (positive ? b.maxX : b.minX)
                : axis == 1 ? (positive ? b.maxY : b.minY)
                : (positive ? b.maxZ : b.minZ);
        Vec3 a, c, d, e;
        if (axis == 0) {
            a = new Vec3(plane, b.minY, b.minZ); c = new Vec3(plane, b.minY, b.maxZ);
            d = new Vec3(plane, b.maxY, b.maxZ); e = new Vec3(plane, b.maxY, b.minZ);
        } else if (axis == 1) {
            a = new Vec3(b.minX, plane, b.minZ); c = new Vec3(b.minX, plane, b.maxZ);
            d = new Vec3(b.maxX, plane, b.maxZ); e = new Vec3(b.maxX, plane, b.minZ);
        } else {
            a = new Vec3(b.minX, b.minY, plane); c = new Vec3(b.maxX, b.minY, plane);
            d = new Vec3(b.maxX, b.maxY, plane); e = new Vec3(b.minX, b.maxY, plane);
        }
        return new Vec3[][]{{a,c},{c,d},{d,e},{e,a}};
    }

    /** Resolve collision/outline geometry against the same block storage that supplied the state. */
    private static VoxelShape getShape(Level level, SubLevel subLevel, BlockPos pos, BlockState state) {
        if (subLevel == null) {
            return state.getShape(level, pos, CollisionContext.empty());
        }
        SubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) return net.minecraft.world.phys.shapes.Shapes.empty();
        ChunkPos chunkPos = new ChunkPos(pos.getX() >> 4, pos.getZ() >> 4);
        if (!container.inBounds(chunkPos)) return net.minecraft.world.phys.shapes.Shapes.empty();
        LevelChunk chunk = container.getChunk(chunkPos);
        return chunk == null
                ? net.minecraft.world.phys.shapes.Shapes.empty()
                : state.getShape(chunk, pos, CollisionContext.empty());
    }

    /** Bounds of the exact door/trapdoor block under the crosshair, not its connected assembly. */
    public static AABB targetBounds(Level level, SubLevel subLevel, BlockPos target) {
        BlockState state = getBlockState(level, subLevel, target);
        VoxelShape shape = getShape(level, subLevel, target, state);
        AABB result = null;
        for (AABB local : shape.toAabbs()) {
            AABB world = local.move(target);
            result = result == null ? world : result.minmax(world);
        }
        return result == null
                ? new AABB(target).inflate(0.001D)
                : result.inflate(0.003D);
    }

    public static AABB bounds(Level level, Set<BlockPos> blocks) {
        return bounds(level, null, blocks);
    }

    public static AABB bounds(Level level, SubLevel subLevel, Set<BlockPos> blocks) {
        // Use the actual outline shape of every door/trapdoor part. Full-cube
        // bounds place progress edges in empty space around thin door panels;
        // shape bounds keep every edge on the visible surface in both the world
        // and Sable's local plot coordinates. Unioning both door halves preserves
        // one continuous outline for the complete two-block door.
        AABB result = null;
        for (BlockPos pos : blocks) {
            BlockState state = getBlockState(level, subLevel, pos);
            VoxelShape shape = getShape(level, subLevel, pos, state);
            for (AABB local : shape.toAabbs()) {
                AABB part = local.move(pos);
                result = result == null ? part : result.minmax(part);
            }
        }
        // A defensive fallback for modded doors that expose an empty outline
        // shape. Normal vanilla and Create door shapes use their real thin panel.
        return result == null ? bounds(blocks).inflate(0.001D) : result.inflate(0.003D);
    }

    public static AABB bounds(Set<BlockPos> blocks) {
        if (blocks.isEmpty()) return new AABB(0, 0, 0, 0, 0, 0);
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (BlockPos pos : blocks) {
            minX = Math.min(minX, pos.getX()); minY = Math.min(minY, pos.getY()); minZ = Math.min(minZ, pos.getZ());
            maxX = Math.max(maxX, pos.getX() + 1); maxY = Math.max(maxY, pos.getY() + 1); maxZ = Math.max(maxZ, pos.getZ() + 1);
        }
        return new AABB(minX, minY, minZ, maxX, maxY, maxZ).inflate(0.0125);
    }
}
