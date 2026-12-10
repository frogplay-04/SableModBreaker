package com.FrogPlay.sablemobbreaker.event;

import com.FrogPlay.sablemobbreaker.SableMobBreaker;
import com.FrogPlay.sablemobbreaker.block.ModBlocks;
import com.FrogPlay.sablemobbreaker.block.BrokenBlockEntity;
import com.FrogPlay.sablemobbreaker.config.ModConfig;
import com.FrogPlay.sablemobbreaker.item.FuelTankItem;
import com.FrogPlay.sablemobbreaker.item.FuelTankFluidHandler;
import com.FrogPlay.sablemobbreaker.item.OxygenTankItem;
import com.FrogPlay.sablemobbreaker.item.PlasmaCutterItem;
import com.FrogPlay.sablemobbreaker.item.WeldingTorchInventory;
import com.FrogPlay.sablemobbreaker.item.WeldingTorchItem;
import com.FrogPlay.sablemobbreaker.network.BlockHealthSyncPacket;
import com.FrogPlay.sablemobbreaker.network.RepairHpNoticePacket;
import com.FrogPlay.sablemobbreaker.util.BlockHealthManager;
import com.FrogPlay.sablemobbreaker.util.DeepSeasCompat;
import com.FrogPlay.sablemobbreaker.util.SubLevelDamageHelper;
import com.FrogPlay.sablemobbreaker.util.SubLevelRaycast;
import com.FrogPlay.sablemobbreaker.util.WeldManager;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3dc;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.plot.PlotChunkHolder;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundBlockDestructionPacket;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.IFluidHandlerItem;
import net.neoforged.neoforge.network.PacketDistributor;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@EventBusSubscriber(modid = SableMobBreaker.MOD_ID)
public class WeldingTorchHandler {


    private static final Set<BlockPos> LOGGED_REPAIR_FAILURES = ConcurrentHashMap.newKeySet();
    private static final int LOGGED_REPAIR_FAILURES_MAX = 256;

    private static void logRepairFailure(BlockPos pos, String message, Throwable t) {
        if (LOGGED_REPAIR_FAILURES.size() > LOGGED_REPAIR_FAILURES_MAX) {
            LOGGED_REPAIR_FAILURES.clear();
        }
        if (LOGGED_REPAIR_FAILURES.add(pos.immutable())) {
            SableMobBreaker.LOGGER.error(message + " at {}: {}", pos, t.toString());
        }
    }

    private static class MiningData {
        BlockPos pos;
        BlockState state;
        SubLevel subLevel;
        BlockPos subLevelLocalPos;
        float progress;
        float subLevelDamageRemainder;
        boolean pendingBreak;
    }
    private static final java.util.Map<UUID, MiningData> MINING_DATA = new ConcurrentHashMap<>();

    /**
     * ServerLevel.destroyBlockProgress deliberately excludes the player whose id is
     * supplied as breakerId. The plasma cutter does not use vanilla's local mining
     * controller, so explicitly send the destruction stage to its user as well.
     */
    private static void sendPlasmaMiningStage(Level level, Player player, BlockPos pos, int stage) {
        if (pos == null || !(level instanceof ServerLevel serverLevel)) return;
        int breakerId = player.getId();
        serverLevel.destroyBlockProgress(breakerId, pos, stage); // other nearby players
        if (player instanceof ServerPlayer serverPlayer) {
            serverPlayer.connection.send(new ClientboundBlockDestructionPacket(breakerId, pos, stage));
        }
    }

    private static void clearPlasmaMiningStage(Level level, Player player, MiningData data) {
        if (data != null && data.pos != null && data.subLevel == null) {
            sendPlasmaMiningStage(level, player, data.pos, -1);
        }
    }

    @SubscribeEvent
    public static void registerCapabilities(RegisterCapabilitiesEvent event) {
        event.registerItem(Capabilities.ItemHandler.ITEM,
                (stack, ctx) -> new WeldingTorchInventory(stack),
                SableMobBreaker.WELDING_TORCH.get());
        event.registerItem(Capabilities.FluidHandler.ITEM,
                (stack, ctx) -> new FuelTankFluidHandler(stack),
                SableMobBreaker.FUEL_TANK.get());
    }

    @SubscribeEvent
    public static void onAttackEntity(AttackEntityEvent event) {
        if (event.getEntity().getMainHandItem().getItem() instanceof WeldingTorchItem) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        Player player = event.getEntity();
        if (player.level().isClientSide()) return;

        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (stack.getItem() instanceof WeldingTorchItem || stack.getItem() instanceof PlasmaCutterItem) {
                int fuse = WeldingTorchItem.getFuse(stack);
                if (fuse > 0) {
                    fuse--;
                    WeldingTorchItem.setFuse(stack, fuse);
                    if (fuse % 5 == 0) {
                        player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
                                SoundEvents.TNT_PRIMED, SoundSource.PLAYERS, 0.5f, 1.0f);
                    }
                    if (fuse <= 0) {
                        player.level().explode(null, player.getX(), player.getY() + 0.5, player.getZ(),
                                3.0f, Level.ExplosionInteraction.BLOCK);
                        stack.shrink(1);
                        player.hurt(player.damageSources().explosion(null), 10.0f);
                        return;
                    }
                }
            }
        }

        ItemStack mainHand = player.getMainHandItem();
        Level level = player.level();
        boolean rightUse = DoorWeldHandler.isRightUse(player.getUUID());

        if (mainHand.getItem() instanceof WeldingTorchItem
                && (WeldingTorchItem.isOn(mainHand) || rightUse)) {
            ItemStack bottle = WeldingTorchItem.getBottle(mainHand);

            if (bottle.getItem() instanceof OxygenTankItem) {
                level.explode(null, player.getX(), player.getY() + 0.5, player.getZ(),
                        3.0f, Level.ExplosionInteraction.BLOCK);
                mainHand.shrink(1);
                player.hurt(player.damageSources().explosion(null), 10.0f);
                return;
            }

            int fuel = getFuelAmount(bottle);

            if (fuel <= 0) {
                WeldingTorchItem.setOn(mainHand, false);
                DoorWeldHandler.setRightUse(player.getUUID(), false);
                level.playSound(null, player.getX(), player.getY(), player.getZ(),
                        SoundEvents.FIRE_EXTINGUISH, SoundSource.PLAYERS, 0.5f, 1.0f);
                return;
            }

            if (player.tickCount % 2 == 0 && level instanceof ServerLevel serverLevel) {
                Vec3 look = player.getLookAngle();
                Vec3 start = player.getEyePosition().add(look.scale(1.2));
                if (player instanceof ServerPlayer serverPlayer) {
                    serverLevel.sendParticles(serverPlayer, ParticleTypes.FLAME, true,
                            start.x, start.y, start.z, 3, 0.05, 0.05, 0.05, 0.01);
                    serverLevel.sendParticles(serverPlayer, ParticleTypes.SMOKE, true,
                            start.x, start.y, start.z, 2, 0.05, 0.05, 0.05, 0.01);
                }
            }

            if (player.tickCount % 10 == 0) {
                List<LivingEntity> entities = level.getEntitiesOfClass(
                        LivingEntity.class,
                        player.getBoundingBox().inflate(1.5),
                        e -> !(e instanceof Player));
                for (LivingEntity mob : entities) {
                    mob.igniteForSeconds(2);
                    mob.hurt(player.damageSources().playerAttack(player), 1.0f);
                    if (level instanceof ServerLevel serverLevel) {
                        serverLevel.sendParticles(ParticleTypes.FLAME,
                                mob.getX(), mob.getY() + 1, mob.getZ(),
                                5, 0.2, 0.2, 0.2, 0.05);
                    }
                }
            }

            if (WeldingTorchItem.isOn(mainHand) && !rightUse && player.tickCount % 5 == 0) {
                SubLevelContainer container = SubLevelContainer.getContainer(level);
                if (container != null) {
                    Vec3 rayStart = player.getEyePosition();
                    Vec3 rayEnd = rayStart.add(player.getLookAngle().scale(6.0D));
                    SubLevel targetSubLevel = null;
                    double closestHit = Double.MAX_VALUE;

                    for (SubLevel sl : container.getAllSubLevels()) {
                        if (sl.isRemoved()) continue;
                        BoundingBox3dc box = sl.boundingBox();
                        AABB worldBounds = new AABB(box.minX(), box.minY(), box.minZ(),
                                box.maxX(), box.maxY(), box.maxZ());
                        java.util.Optional<Vec3> hit = worldBounds.clip(rayStart, rayEnd);
                        if (hit.isPresent()) {
                            double distance = hit.get().distanceToSqr(rayStart);
                            if (distance < closestHit) {
                                closestHit = distance;
                                targetSubLevel = sl;
                            }
                        }
                    }

                    if (targetSubLevel != null) {
                        int maxToRepair = Math.min(ModConfig.WELD_REPAIR_MAX_BLOCKS.get(), fuel);
                        int repaired = autoRepair(player, targetSubLevel, true, maxToRepair);
                        if (repaired > 0) {
                            int cost = autoRepair(player, targetSubLevel, false, repaired);
                            if (cost > 0) {
                                drainFuel(bottle, cost);
                                WeldingTorchItem.setBottle(mainHand, bottle);
                                level.playSound(null, player.getX(), player.getY(), player.getZ(),
                                        SoundEvents.FIRE_AMBIENT, SoundSource.PLAYERS, 0.5f, 1.5f);
                            }
                        }
                    }
                }
            }

            if (player.tickCount % 20 == 0) {
                drainFuel(bottle, 1);
                WeldingTorchItem.setBottle(mainHand, bottle);
                if (getFuelAmount(bottle) <= 0) {
                    WeldingTorchItem.setOn(mainHand, false);
                    DoorWeldHandler.setRightUse(player.getUUID(), false);
                    level.playSound(null, player.getX(), player.getY(), player.getZ(),
                            SoundEvents.FIRE_EXTINGUISH, SoundSource.PLAYERS, 0.5f, 1.0f);
                }
            }
        }

        if (mainHand.getItem() instanceof PlasmaCutterItem
                && (PlasmaCutterItem.isOn(mainHand) || rightUse)) {
            ItemStack bottle = PlasmaCutterItem.getBottle(mainHand);

            if (bottle.getItem() instanceof FuelTankItem || getFuelAmount(bottle) > 0) {
                level.explode(null, player.getX(), player.getY() + 0.5, player.getZ(), 3.0f, Level.ExplosionInteraction.BLOCK);
                mainHand.shrink(1);
                player.hurt(player.damageSources().explosion(null), 10.0f);
                return;
            }

            int air = 0;
            if (bottle.getItem() instanceof OxygenTankItem) {
                air = OxygenTankItem.getAir(bottle);
            }
            if (air <= 0) {
                PlasmaCutterItem.setOn(mainHand, false);
                DoorWeldHandler.setRightUse(player.getUUID(), false);
                level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.FIRE_EXTINGUISH, SoundSource.PLAYERS, 0.5f, 1.0f);
                return;
            }

            if (rightUse && !PlasmaCutterItem.isOn(mainHand) && player.tickCount % 20 == 0) {
                OxygenTankItem.setAir(bottle, Math.max(0, air - 1));
                PlasmaCutterItem.setBottle(mainHand, bottle);
            }

            if (player.tickCount % 2 == 0 && level instanceof ServerLevel serverLevel) {
                Vec3 look = player.getLookAngle();
                Vec3 start = player.getEyePosition().add(look.scale(1.2));
                if (player instanceof ServerPlayer serverPlayer) {
                    serverLevel.sendParticles(serverPlayer, ParticleTypes.SOUL_FIRE_FLAME, true, start.x, start.y, start.z, 3, 0.05, 0.05, 0.05, 0.01);
                }
            }

            // Plasma cutter: same periodic close-range damage as the welding torch.
            if (player.tickCount % 10 == 0) {
                List<LivingEntity> entities = level.getEntitiesOfClass(
                        LivingEntity.class,
                        player.getBoundingBox().inflate(1.5),
                        e -> e != player && !(e instanceof Player));
                for (LivingEntity mob : entities) {
                    mob.igniteForSeconds(2);
                    mob.hurt(player.damageSources().playerAttack(player), 1.0F);
                    if (level instanceof ServerLevel serverLevel) {
                        serverLevel.sendParticles(ParticleTypes.SOUL_FIRE_FLAME,
                                mob.getX(), mob.getY() + 1.0D, mob.getZ(),
                                5, 0.2D, 0.2D, 0.2D, 0.05D);
                    }
                }
            }

            if (PlasmaCutterItem.isOn(mainHand) && !rightUse) {
            Vec3 eyePos = player.getEyePosition();
            Vec3 lookVec = player.getLookAngle();
            Vec3 targetVec = eyePos.add(lookVec.scale(4.5));

            boolean hitSomething = false;
            MiningData data = MINING_DATA.computeIfAbsent(player.getUUID(), k -> new MiningData());

            ClipContext clipContext = new ClipContext(eyePos, targetVec, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player);
            BlockHitResult hitResult = level.clip(clipContext);

            double vanillaHitDistance = hitResult.getType() == HitResult.Type.BLOCK
                    ? eyePos.distanceTo(hitResult.getLocation()) : Double.MAX_VALUE;
            if (hitResult.getType() == HitResult.Type.BLOCK) {
                BlockPos hitPos = hitResult.getBlockPos();
                BlockState hitState = level.getBlockState(hitPos);

                if (WeldManager.isWelded(level, hitPos)) {
                    clearPlasmaMiningStage(level, player, data);
                    data.pos = null;
                    data.state = null;
                    data.subLevel = null;
                    data.subLevelLocalPos = null;
                    data.progress = 0.0F;
                    data.subLevelDamageRemainder = 0.0F;
                    data.pendingBreak = false;
                    hitSomething = false;
                } else if (!hitState.isAir() && hitState.getDestroySpeed(level, hitPos) >= 0) {
                    if (!hitPos.equals(data.pos) || data.subLevel != null) {
                        clearPlasmaMiningStage(level, player, data);
                        data.pos = hitPos.immutable();
                        data.state = hitState;
                        data.subLevel = null;
                        data.subLevelLocalPos = null;
                        data.progress = 0.0F;
                        data.subLevelDamageRemainder = 0.0F;
                        data.pendingBreak = false;
                    } else {
                        data.state = hitState;
                    }
                    hitSomething = true;
                }
            }
            {
                // Sable raycast must also work when the player is already inside
                // the sub-level bounds (for example, standing on the construction).
                SubLevelRaycast.Hit subLevelHit = SubLevelRaycast.trace(
                        level, eyePos, lookVec, 4.5D,
                        state -> !state.isAir()
                                && !state.is(ModBlocks.BROKEN_BLOCK.get())
                                && !SubLevelDamageHelper.isIgnoredBlock(state)
                );

                if (subLevelHit != null && subLevelHit.distance() <= vanillaHitDistance + 0.20D) {
                    SubLevel bestSubLevel = subLevelHit.subLevel();
                    BlockPos bestLocalPos = subLevelHit.localPos();
                    boolean changedTarget = data.subLevel != bestSubLevel
                            || data.subLevelLocalPos == null
                            || !data.subLevelLocalPos.equals(bestLocalPos);
                    if (data.subLevel == null && data.pos != null) {
                        clearPlasmaMiningStage(level, player, data);
                    }
                    data.subLevel = bestSubLevel;
                    data.subLevelLocalPos = bestLocalPos;
                    data.pos = BlockPos.containing(subLevelHit.worldLocation());
                    data.state = subLevelHit.state();
                    if (changedTarget) {
                        data.progress = 0.0F;
                        data.subLevelDamageRemainder = 0.0F;
                        data.pendingBreak = false;
                    }
                    hitSomething = true;
                }
            }


            if (hitSomething && data.state != null) {
                if (data.subLevel != null && data.subLevelLocalPos != null) {
                    SubLevelContainer container = SubLevelContainer.getContainer(level);
                    if (container != null) {
                        ChunkPos chunkPos = new ChunkPos(data.subLevelLocalPos.getX() >> 4,
                                data.subLevelLocalPos.getZ() >> 4);
                        LevelChunk subLevelChunk = container.inBounds(chunkPos)
                                ? container.getChunk(chunkPos) : null;

                        if (subLevelChunk != null) {
                            BlockState currentState = subLevelChunk.getBlockState(data.subLevelLocalPos);
                            if (currentState.isAir() || currentState.is(ModBlocks.BROKEN_BLOCK.get())
                                    || SubLevelDamageHelper.isIgnoredBlock(currentState)
                                    || currentState.getDestroySpeed(subLevelChunk, data.subLevelLocalPos) < 0.0F) {
                                hitSomething = false;
                            } else {
                                // Sable-конструкции получают тот же учёт HP, что и при ударах мобов.
                                // Один импульс плазмореза снимает ровно 5 HP.
                                Vec3 blockCenterWorld = data.subLevel.logicalPose().transformPosition(
                                        new Vec3(data.subLevelLocalPos.getX() + 0.5,
                                                data.subLevelLocalPos.getY() + 0.5,
                                                data.subLevelLocalPos.getZ() + 0.5));
                                if (player.tickCount % 5 == 0) {
                                    SubLevelDamageHelper.damageBlockExact(
                                            level, data.subLevel, blockCenterWorld, 5);
                                    if (SubLevelDamageHelper.isBlockDead(level, data.subLevel, blockCenterWorld)) {
                                        data.progress = 0.0F;
                                        data.subLevelDamageRemainder = 0.0F;
                                        OxygenTankItem.setAir(bottle, Math.max(0, air - 10));
                                        PlasmaCutterItem.setBottle(mainHand, bottle);
                                    }
                                }
                            }
                        } else {
                            hitSomething = false;
                        }
                    } else {
                        hitSomething = false;
                    }
                } else {
                    // Use vanilla's block hardness calculation, but keep the completed
                    // destroy stage alive for one server tick before removing the block.
                    // Without this hold, very soft blocks can receive stage 9 and -1 in
                    // the same tick, so the client never renders any cracks.
                    boolean finishMiningNow = data.pendingBreak;
                    if (!finishMiningNow) {
                        float destroyProgress = data.state.getDestroyProgress(player, level, data.pos);
                        if (destroyProgress > 0.0F && Float.isFinite(destroyProgress)) {
                            data.progress += destroyProgress;
                        }
                    }

                    if (data.progress > 0.0F) {
                        int stage = Math.min(9, Math.max(0,
                                (int) Math.ceil(data.progress * 10.0F) - 1));
                        sendPlasmaMiningStage(level, player, data.pos, stage);
                    }

                    if (!finishMiningNow && data.progress >= 1.0F) {
                        // Hold at stage 9 for at least one complete client render tick.
                        data.pendingBreak = true;
                        data.progress = 0.99F;
                    } else if (finishMiningNow) {
                        data.pendingBreak = false;
                        List<LivingEntity> entities = level.getEntitiesOfClass(
                                LivingEntity.class,
                                new AABB(data.pos).inflate(1.0),
                                e -> !(e instanceof Player));
                        for (LivingEntity mob : entities) {
                            mob.hurt(player.damageSources().playerAttack(player), 2.0f);
                            mob.igniteForSeconds(1);
                        }

                        boolean isUnderwater = true;
                        for (Direction dir : Direction.values()) {
                            if (level.getBlockState(data.pos.relative(dir)).isAir()) {
                                isUnderwater = false;
                                break;
                            }
                        }

                        if (isUnderwater) {
                            level.destroyBlock(data.pos, true, player);
                            level.setBlockAndUpdate(data.pos, Blocks.WATER.defaultBlockState());
                            level.playSound(null, data.pos, SoundEvents.FIRE_EXTINGUISH,
                                    SoundSource.BLOCKS, 1.0f, 1.0f);
                        } else {
                            level.destroyBlock(data.pos, true, player);
                        }

                        sendPlasmaMiningStage(level, player, data.pos, -1);

                        data.progress = 0.0F;
                        OxygenTankItem.setAir(bottle, Math.max(0, air - 10));
                        PlasmaCutterItem.setBottle(mainHand, bottle);
                    }
                }
            }

            if (!hitSomething) {
                clearPlasmaMiningStage(level, player, data);
                data.progress = 0.0F;
                data.subLevelDamageRemainder = 0.0F;
                data.pendingBreak = false;
                data.pos = null;
                data.state = null;
                data.subLevel = null;
                data.subLevelLocalPos = null;
            }
            } else {
                MiningData oldMining = MINING_DATA.remove(player.getUUID());
                clearPlasmaMiningStage(level, player, oldMining);
            }
        } else {
            MiningData oldMining = MINING_DATA.remove(player.getUUID());
            clearPlasmaMiningStage(level, player, oldMining);
        }
    }

    private static BlockState getSubLevelBlockState(SubLevelContainer container, BlockPos pos) {
        ChunkPos cp = new ChunkPos(pos.getX() >> 4, pos.getZ() >> 4);
        if (!container.inBounds(cp)) return null;
        LevelChunk chunk = container.getChunk(cp);
        return chunk == null ? null : chunk.getBlockState(pos);
    }

    @SubscribeEvent
    public static void onEntityTick(EntityTickEvent.Post event) {
        if (event.getEntity().level().isClientSide()) return;
        if (event.getEntity() instanceof ItemEntity itemEntity) {
            ItemStack stack = itemEntity.getItem();
            if (stack.getItem() instanceof WeldingTorchItem || stack.getItem() instanceof PlasmaCutterItem) {
                int fuse = WeldingTorchItem.getFuse(stack);
                if (fuse > 0) {
                    fuse--;
                    WeldingTorchItem.setFuse(stack, fuse);
                    itemEntity.setItem(stack);
                    if (fuse <= 0) {
                        itemEntity.level().explode(null, itemEntity.getX(), itemEntity.getY() + 0.5,
                                itemEntity.getZ(), 3.0f, Level.ExplosionInteraction.BLOCK);
                        itemEntity.discard();
                    }
                }
            }
        }
    }

    private static int autoRepair(Player player, SubLevel subLevel, boolean simulate, int maxBlocks) {
        if (maxBlocks <= 0 || subLevel == null || subLevel.isRemoved()) return 0;
        Level level = player.level();
        UUID subId = subLevel.getUniqueId();
        if (subId == null) return 0;

        Vec3 worldStart = player.getEyePosition();
        Vec3 worldDirection = player.getLookAngle().normalize();
        java.util.Set<BlockPos> visited = new java.util.HashSet<>();
        int repaired = 0;
        int repairRange = 6;
        for (double distance = 0.15D; distance <= repairRange; distance += 0.08D) {
            Vec3 worldPoint = worldStart.add(worldDirection.scale(distance));
            Vec3 localPoint = subLevel.logicalPose().transformPositionInverse(worldPoint);
            BlockPos localPos = BlockPos.containing(localPoint.x, localPoint.y, localPoint.z);
            if (!visited.add(localPos)) continue;

            ChunkPos cp = new ChunkPos(localPos.getX() >> 4, localPos.getZ() >> 4);
            SubLevelContainer container = SubLevelContainer.getContainer(level);
            if (container == null || !container.inBounds(cp)) continue;
            LevelChunk chunk = container.getChunk(cp);
            if (chunk == null) continue;

            BlockState state = chunk.getBlockState(localPos);
            boolean pressureCrack = DeepSeasCompat.hasPressureCrack(subId, localPos);
            boolean candidate = pressureCrack || state.is(ModBlocks.BROKEN_BLOCK.get());
            if (!candidate && !state.isAir()) {
                BlockEntity be = chunk.getBlockEntity(localPos);
                int maxHp = BlockHealthManager.getMaxHp(state, be);
                int currentHp = BlockHealthManager.getHp(subId, localPos.getX(), localPos.getY(), localPos.getZ(), state, be);
                candidate = currentHp < maxHp;
                // An intact block blocks the repair ray; do not repair through walls.
                if (!candidate) break;
            }
            if (!candidate) continue;

            if (repairBlock(level, subLevel, subId, localPos, worldPoint, player, simulate)) {
                repaired++;
                if (repaired >= maxBlocks) break;
            }
        }
        return repaired;
    }

    public static boolean isValidBottle(ItemStack bottle) {
        return isOxygenBottle(bottle) || getFuelAmount(bottle) > 0 || isCustomFuelBottle(bottle);
    }

    public static boolean isOxygenBottle(ItemStack bottle) {
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(bottle.getItem());
        String path = id.getPath();
        String namespace = id.getNamespace();
        if (ModList.get().isLoaded("scguns") && namespace.equals("scguns") && path.contains("air_canister")) {
            CustomData data = bottle.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY);
            return data.copyTag().getInt("AirStored") > 0;
        }
        if (path.contains("backtank") || path.contains("netherite_tank") || path.contains("netherite_backtank")
                || path.contains("oxygen") || path.contains("air") || path.contains("canister") || path.contains("bottle")) {
            if (getFuelAmount(bottle) > 0) return false;
            return true;
        }
        return false;
    }

    private static boolean isCustomFuelBottle(ItemStack bottle) {
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(bottle.getItem());
        if (id.equals(ResourceLocation.fromNamespaceAndPath(SableMobBreaker.MOD_ID, "fuel_tank"))) return true;
        return id.getNamespace().equals("tfmg")
                && (id.getPath().contains("propane") || id.getPath().contains("butane"));
    }

    public static int getFuelAmount(ItemStack bottle) {
        IFluidHandlerItem handler = bottle.getCapability(Capabilities.FluidHandler.ITEM);
        if (handler != null) {
            FluidStack fluid = handler.getFluidInTank(0);
            if (!fluid.isEmpty()) {
                String id = BuiltInRegistries.FLUID.getKey(fluid.getFluid()).toString();
                if (id.contains("propane") || id.contains("butane")) {
                    return fluid.getAmount();
                }
            }
        }
        if (isCustomFuelBottle(bottle)) {
            CustomData data = bottle.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY);
            return Math.min(2000, data.copyTag().getInt("GasStored"));
        }
        return 0;
    }

    private static void drainFuel(ItemStack bottle, int amount) {
        IFluidHandlerItem handler = bottle.getCapability(Capabilities.FluidHandler.ITEM);
        if (handler != null) {
            FluidStack fluid = handler.getFluidInTank(0);
            if (!fluid.isEmpty()) {
                String id = BuiltInRegistries.FLUID.getKey(fluid.getFluid()).toString();
                if (id.contains("propane") || id.contains("butane")) {
                    handler.drain(amount, IFluidHandler.FluidAction.EXECUTE);
                    return;
                }
            }
        }
        if (isCustomFuelBottle(bottle)) {
            CustomData data = bottle.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY);
            CompoundTag tag = data.copyTag();
            int current = tag.contains("GasStored") ? tag.getInt("GasStored") : 0;
            tag.putInt("GasStored", Math.max(0, current - amount));
            bottle.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        }
    }

    private static boolean repairBlock(Level level, SubLevel subLevel, UUID subId,
                                       BlockPos plotGridBlockPos, Vec3 hitVec, Player player, boolean simulate) {
        int y = plotGridBlockPos.getY();
        if (y < level.getMinBuildHeight() || y >= level.getMaxBuildHeight()) return false;
        if (!(level instanceof ServerLevel serverLevel)) return false;

        ChunkPos cp = new ChunkPos(plotGridBlockPos.getX() >> 4, plotGridBlockPos.getZ() >> 4);
        SubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null || !container.inBounds(cp)) return false;
        LevelChunk chunk = container.getChunk(cp);
        PlotChunkHolder holder = container.getChunkHolder(cp);
        if (chunk == null || holder == null) return false;

        int localX = plotGridBlockPos.getX() & 15;
        int localZ = plotGridBlockPos.getZ() & 15;
        // LevelChunk APIs use absolute plot coordinates; only LevelChunkSection uses x/z masked to 0..15.
        BlockPos blockInChunk = plotGridBlockPos.immutable();
        BlockState state = chunk.getBlockState(blockInChunk);
        BlockEntity blockEntity = chunk.getBlockEntity(blockInChunk);

        // Deep Seas pressure cracks are stored in its own per-submarine ledger.
        // Each successful welding pulse removes one pressure-crack stage.
        if (DeepSeasCompat.hasPressureCrack(subId, blockInChunk)) {
            if (simulate) return true;
            return DeepSeasCompat.repairPressureCrack(subId, blockInChunk, level);
        }

        BlockHealthManager.SavedBlock saved = getSavedBrokenBlock(subId, blockInChunk, blockEntity);
        int repairAmount = ModConfig.REPAIR_HP_PER_PULSE.get();

        // Restore a destroyed multiblock atomically. If either half of a door is
        // targeted, both saved halves are restored together with the same HP pool.
        if (saved != null && state.is(ModBlocks.BROKEN_BLOCK.get())) {
            List<RepairPart> restoreParts = new java.util.ArrayList<>();
            restoreParts.add(new RepairPart(blockInChunk, saved));
            BlockPos hpPos = blockInChunk;
            BlockState hpState = saved.state();
            CompoundTag hpNbt = saved.nbt();

            if (saved.state().hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)) {
                DoubleBlockHalf half = saved.state().getValue(BlockStateProperties.DOUBLE_BLOCK_HALF);
                BlockPos otherPos = half == DoubleBlockHalf.LOWER ? blockInChunk.above() : blockInChunk.below();
                BlockState otherBrokenState = chunk.getBlockState(otherPos);
                BlockEntity otherBe = chunk.getBlockEntity(otherPos);
                BlockHealthManager.SavedBlock otherSaved = getSavedBrokenBlock(subId, otherPos, otherBe);
                if (!otherBrokenState.is(ModBlocks.BROKEN_BLOCK.get()) || otherSaved == null
                        || otherSaved.state().getBlock() != saved.state().getBlock()
                        || !otherSaved.state().hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)
                        || otherSaved.state().getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == half) {
                    // Never recreate just one door half; that would leave a broken or
                    // floating multiblock after the user has spent repair fuel.
                    return false;
                }
                restoreParts.add(new RepairPart(otherPos.immutable(), otherSaved));
                if (half == DoubleBlockHalf.LOWER) {
                    hpPos = blockInChunk;
                    hpState = saved.state();
                } else {
                    hpPos = otherPos;
                    hpState = otherSaved.state();
                    hpNbt = otherSaved.nbt();
                }
            }

            if (simulate) return true;
            try {
                int maxHp = BlockHealthManager.getMaxHp(hpState, hpNbt);
                int restoredHp = Math.min(maxHp, repairAmount);

                for (RepairPart part : restoreParts) {
                    BlockPos restorePos = part.pos();
                    BlockState currentBrokenState = chunk.getBlockState(restorePos);
                    BlockState restoredState = part.saved().state();
                    // Go through LevelChunk.setBlockState instead of mutating the
                    // LevelChunkSection directly. Sable's chunk mixin observes this
                    // call and rebuilds the physical plot collision data immediately.
                    BlockState replaced = chunk.setBlockState(restorePos, restoredState, false);
                    if (replaced == null) {
                        throw new IllegalStateException("Failed to restore plot block at " + restorePos);
                    }
                    chunk.removeBlockEntity(restorePos);

                    if (part.saved().nbt() != null) {
                        BlockEntity restoredBe = BlockEntity.loadStatic(
                                restorePos, restoredState, part.saved().nbt(), level.registryAccess());
                        if (restoredBe != null) chunk.setBlockEntity(restoredBe);
                    }
                    chunk.setUnsaved(true);
                    holder.blockChanged(restorePos);
                    BlockHealthManager.reset(subId, restorePos.getX(), restorePos.getY(), restorePos.getZ());
                    BlockHealthManager.removeDestroyedBlock(subId, restorePos.getX(), restorePos.getY(), restorePos.getZ());
                }

                BlockHealthManager.setHp(subId, hpPos.getX(), hpPos.getY(), hpPos.getZ(), restoredHp);
                for (RepairPart part : restoreParts) {
                    sendRepairUpdate(serverLevel, part.pos(), subId, restoredHp, maxHp, hitVec);
                    if (player instanceof ServerPlayer serverPlayer && !isWearingCreateGoggles(serverPlayer)) {
                        PacketDistributor.sendToPlayer(serverPlayer, new RepairHpNoticePacket(
                                subId, part.pos().getX(), part.pos().getY(), part.pos().getZ(), restoredHp, maxHp));
                    }
                }
                return true;
            } catch (Throwable t) {
                logRepairFailure(plotGridBlockPos, "[SMB] gradual broken-block restoration failed", t);
                return false;
            }
        }

        if (state.isAir() || state.is(ModBlocks.BROKEN_BLOCK.get())) return false;

        // Intact two-half blocks share a single HP entry at the lower half. Welding
        // either half repairs the same pool and syncs the same value to both overlays.
        List<BlockPos> hpParts = new java.util.ArrayList<>();
        hpParts.add(blockInChunk);
        BlockPos hpPos = blockInChunk;
        BlockState hpState = state;
        BlockEntity hpEntity = blockEntity;
        if (state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)) {
            DoubleBlockHalf half = state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF);
            BlockPos otherPos = half == DoubleBlockHalf.LOWER ? blockInChunk.above() : blockInChunk.below();
            BlockState otherState = chunk.getBlockState(otherPos);
            if (otherState.getBlock() == state.getBlock()
                    && otherState.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)
                    && otherState.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) != half) {
                hpParts.add(otherPos.immutable());
                if (half == DoubleBlockHalf.UPPER) {
                    hpPos = otherPos;
                    hpState = otherState;
                    hpEntity = chunk.getBlockEntity(otherPos);
                }
                for (BlockPos partPos : hpParts) {
                    if (!partPos.equals(hpPos)) {
                        BlockHealthManager.reset(subId, partPos.getX(), partPos.getY(), partPos.getZ());
                    }
                }
            }
        }

        int maxHp = BlockHealthManager.getMaxHp(hpState, hpEntity);
        int currentHp = BlockHealthManager.getHp(subId, hpPos.getX(), hpPos.getY(), hpPos.getZ(), hpState, hpEntity);
        if (currentHp >= maxHp) return false;
        if (simulate) return true;

        int newHp = Math.min(maxHp, currentHp + repairAmount);
        BlockHealthManager.setHp(subId, hpPos.getX(), hpPos.getY(), hpPos.getZ(), newHp);
        for (BlockPos partPos : hpParts) {
            sendRepairUpdate(serverLevel, partPos, subId, newHp, maxHp, hitVec);
            if (player instanceof ServerPlayer serverPlayer && !isWearingCreateGoggles(serverPlayer)) {
                PacketDistributor.sendToPlayer(serverPlayer, new RepairHpNoticePacket(
                        subId, partPos.getX(), partPos.getY(), partPos.getZ(), newHp, maxHp));
            }
        }
        return true;
    }

    private record RepairPart(BlockPos pos, BlockHealthManager.SavedBlock saved) {
    }

    private static BlockHealthManager.SavedBlock getSavedBrokenBlock(UUID subId,
                                                                       BlockPos pos, BlockEntity blockEntity) {
        BlockHealthManager.SavedBlock saved = BlockHealthManager.getDestroyedBlock(
                subId, pos.getX(), pos.getY(), pos.getZ());
        if (saved == null && blockEntity instanceof BrokenBlockEntity brokenEntity
                && brokenEntity.getOriginalState() != null) {
            saved = new BlockHealthManager.SavedBlock(
                    brokenEntity.getOriginalState(), brokenEntity.getOriginalNbt());
        }
        return saved;
    }

    private static boolean isWearingCreateGoggles(ServerPlayer player) {
        if (isCreateGogglesItem(player.getItemBySlot(EquipmentSlot.HEAD))) return true;
        if (!ModList.get().isLoaded("curios")) return false;
        try {
            ClassLoader loader = player.getClass().getClassLoader();
            Class<?> api = Class.forName("top.theillusivec4.curios.api.CuriosApi", false, loader);
            Object result = api.getMethod("getCuriosInventory", LivingEntity.class).invoke(null, player);
            if (!(result instanceof java.util.Optional<?> optional) || optional.isEmpty()) return false;

            Class<?> handlerApi = Class.forName(
                    "top.theillusivec4.curios.api.type.capability.ICuriosItemHandler", false, loader);
            java.lang.reflect.Method findFirst = handlerApi.getMethod(
                    "findFirstCurio", java.util.function.Predicate.class, String.class);
            Object found = findFirst.invoke(optional.get(),
                    (java.util.function.Predicate<ItemStack>) WeldingTorchHandler::isCreateGogglesItem,
                    "head");
            if (!(found instanceof java.util.Optional<?> foundOptional) || foundOptional.isEmpty()) return false;
            Object slotResult = foundOptional.get();
            ItemStack stack = (ItemStack) slotResult.getClass().getMethod("stack").invoke(slotResult);
            return isCreateGogglesItem(stack);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean isCreateGogglesItem(ItemStack stack) {
        if (stack.isEmpty()) return false;
        ResourceLocation itemId = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return ResourceLocation.fromNamespaceAndPath("create", "goggles").equals(itemId);
    }

    private static void sendRepairUpdate(ServerLevel level, BlockPos pos, UUID subId,
                                         int hp, int maxHp, Vec3 hitVec) {
        BlockHealthSyncPacket hpPacket = new BlockHealthSyncPacket(
                subId, pos.getX(), pos.getY(), pos.getZ(), hp, maxHp);
        for (ServerPlayer viewer : level.players()) {
            if (viewer.distanceToSqr(hitVec.x, hitVec.y, hitVec.z) < 4096) {
                PacketDistributor.sendToPlayer(viewer, hpPacket);
            }
        }
    }
}
