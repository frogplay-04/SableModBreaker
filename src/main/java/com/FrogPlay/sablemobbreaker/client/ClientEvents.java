package com.FrogPlay.sablemobbreaker.client;

import com.FrogPlay.sablemobbreaker.SableMobBreaker;
import com.FrogPlay.sablemobbreaker.item.PlasmaCutterItem;
import com.FrogPlay.sablemobbreaker.item.WeldingTorchItem;
import com.FrogPlay.sablemobbreaker.network.SetTorchStatePacket;
import com.FrogPlay.sablemobbreaker.network.SetToolUsePacket;
import com.FrogPlay.sablemobbreaker.util.WeldGeometry;
import com.FrogPlay.sablemobbreaker.util.SubLevelRaycast;
import com.FrogPlay.sablemobbreaker.util.TwoHandedToolHelper;
import com.FrogPlay.sablemobbreaker.mixin.client.ItemInHandRendererAccessor;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import com.mojang.blaze3d.vertex.SheetedDecalTextureGenerator;
import net.minecraft.client.resources.model.ModelBakery;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;
import com.mojang.math.Axis;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.RenderArmEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector4f;
import org.joml.Matrix3f;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.BitSet;

@EventBusSubscriber(modid = SableMobBreaker.MOD_ID, value = Dist.CLIENT)
public class ClientEvents {

    private static final double RADIUS = 20.0;
    private static final int RESCAN_INTERVAL = 10;

    private static final int BLOCKS = 10;
    private static final int BLOCK_W = 6;
    private static final int BLOCK_H = 5;
    private static final int GAP = 2;
    private static final int TOTAL_W = BLOCKS * BLOCK_W + (BLOCKS - 1) * GAP;

    private static final int LIME = 0xFF55FF55;
    private static final int RED = 0xFFFF3333;
    private static final int BORDER = 0xFF202020;
    private static final int BG = 0x80000000;

    private record Label(double x, double y, double z, int hp, int maxHp, double distSq) {}

    private static final List<Label> LABELS = new ArrayList<>();
    private static final java.util.Map<BlockHealthClientData.Key, Integer> RECENTLY_REPAIRED = new java.util.concurrent.ConcurrentHashMap<>();
    private static int tickCounter = RESCAN_INTERVAL;
    private static boolean wasAttackDown = false;
    private static boolean wasUseDown = false;
    private static BitSet clientWeldTrace = new BitSet(48);
    private static String clientWeldAssembly = "";
    private static int repairNoticeTicks = 0;
    private static int repairNoticeHp = 0;
    private static int repairNoticeMaxHp = 0;

    public static void markSubLevelBlockDirty(UUID subLevelId, int x, int y, int z) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        SubLevel subLevel = getSubLevel(mc.level, subLevelId);
        if (!(subLevel instanceof ClientSubLevel clientSubLevel)) return;
        int sectionX = x >> 4;
        int sectionY = y >> 4;
        int sectionZ = z >> 4;
        clientSubLevel.getRenderData().setDirty(sectionX, sectionY, sectionZ, true);
        if (mc.levelRenderer != null) {
            mc.levelRenderer.setSectionDirty(sectionX, sectionY, sectionZ);
        }
    }

    public static void showRepairHp(UUID subLevelId, int x, int y, int z, int hp, int maxHp) {
        repairNoticeHp = hp;
        repairNoticeMaxHp = maxHp;
        repairNoticeTicks = 20;
        RECENTLY_REPAIRED.put(new BlockHealthClientData.Key(subLevelId, x, y, z), 40);
        markDirty();
    }

    public static void markDirty() {
        tickCounter = 0;
    }

    /**
     * First person: hide the off-hand item and render the player's support arm instead.
     * RenderArmEvent below applies the actual arm transform while that arm model is rendered.
     */
    @SubscribeEvent
    public static void onRenderTwoHandedToolOffHand(RenderHandEvent event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || event.getHand() != net.minecraft.world.InteractionHand.OFF_HAND
                || !TwoHandedToolHelper.isTwoHandedTool(player.getMainHandItem())) {
            return;
        }

        event.setCanceled(true);
        ((ItemInHandRendererAccessor) mc.gameRenderer.itemInHandRenderer)
                .sablemobbreaker$renderPlayerArm(
                        event.getPoseStack(),
                        event.getMultiBufferSource(),
                        event.getPackedLight(),
                        event.getEquipProgress(),
                        event.getSwingProgress(),
                        player.getMainArm().getOpposite()
                );
    }

    /**
     * The first-person arm is rendered by PlayerRenderer as a single model part.
     * Rotate and shift the support arm toward the tool's forward grip; the item itself
     * remains rendered by the normal hand renderer.
     */
    @SubscribeEvent
    public static void onRenderTwoHandedToolSupportArm(RenderArmEvent event) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null || event.getPlayer() != player
                || !TwoHandedToolHelper.isTwoHandedTool(player.getMainHandItem())
                || event.getArm() != player.getMainArm().getOpposite()) {
            return;
        }

        float inward = event.getArm() == HumanoidArm.LEFT ? 1.0F : -1.0F;
        PoseStack poseStack = event.getPoseStack();
        ItemStack held = player.getMainHandItem();
        boolean working = held.getItem() instanceof WeldingTorchItem
                ? WeldingTorchItem.isOn(held)
                : held.getItem() instanceof PlasmaCutterItem && PlasmaCutterItem.isOn(held);
        float partialTick = Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(true);
        float phase = player.tickCount + partialTick;
        float motion = (float) Math.sin(phase * (working ? 0.85F : 0.16F)) * (working ? 1.2F : 0.35F);

        // Bring the support arm toward the forward grip. GeckoLib animates the tool;
        // this player-arm hook adds the matching subtle movement to the first-person arm.
        poseStack.translate(0.18D * inward, -0.05D, -0.09D);
        poseStack.mulPose(Axis.XP.rotationDegrees(-34.0F + motion));
        poseStack.mulPose(Axis.YP.rotationDegrees(21.0F * inward));
        poseStack.mulPose(Axis.ZP.rotationDegrees(-32.0F * inward - motion * 0.35F));
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (repairNoticeTicks > 0) repairNoticeTicks--;
        RECENTLY_REPAIRED.replaceAll((key, ticks) -> ticks - 1);
        RECENTLY_REPAIRED.entrySet().removeIf(entry -> entry.getValue() <= 0);
        if (player == null) {
            wasAttackDown = false;
            wasUseDown = false;
            return;
        }

        boolean isAttackDown = mc.options.keyAttack.isDown();
        boolean isHoldingTool = player.getMainHandItem().getItem() instanceof WeldingTorchItem
                || player.getMainHandItem().getItem() instanceof PlasmaCutterItem;

        if (isAttackDown != wasAttackDown) {
            if (isHoldingTool) {
                PacketDistributor.sendToServer(new SetTorchStatePacket(isAttackDown));
            } else if (wasAttackDown) {
                PacketDistributor.sendToServer(new SetTorchStatePacket(false));
            }
            wasAttackDown = isAttackDown;
        }

        boolean isUseDown = mc.options.keyUse.isDown();
        if (isUseDown != wasUseDown) {
            if (isHoldingTool) {
                PacketDistributor.sendToServer(new SetToolUsePacket(isUseDown));
            } else if (wasUseDown) {
                PacketDistributor.sendToServer(new SetToolUsePacket(false));
            }
            wasUseDown = isUseDown;
        }

        if (--tickCounter <= 0) {
            tickCounter = RESCAN_INTERVAL;
            rescan(player);
        }
    }

    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;

        Vec3 cam = event.getCamera().getPosition();

        MultiBufferSource.BufferSource buffer = mc.renderBuffers().bufferSource();

        SubLevelContainer container = SubLevelContainer.getContainer(mc.level);
        if (container != null) {
            for (var entry : BlockHealthClientData.getAll().entrySet()) {
                var key = entry.getKey();
                var data = entry.getValue();
                if (data.hp() >= data.maxHp()) continue;

                SubLevel subLevel = getSubLevel(mc.level, key.subLevelId());
                if (!(subLevel instanceof ClientSubLevel clientSubLevel)) continue;

                ChunkPos chunkPos = new ChunkPos(key.x() >> 4, key.z() >> 4);
                if (!container.inBounds(chunkPos)) continue;
                LevelChunk plotChunk = container.getChunk(chunkPos);
                if (plotChunk == null) continue;

                BlockPos localPos = new BlockPos(key.x(), key.y(), key.z());
                BlockState state = plotChunk.getBlockState(localPos);
                if (state.isAir()
                        || state.is(com.FrogPlay.sablemobbreaker.block.ModBlocks.BROKEN_BLOCK.get())) continue;

                double damagedFraction = 1.0D - (double) data.hp() / (double) data.maxHp();
                int progress = (int) Math.ceil(damagedFraction * 10.0D) - 1;
                progress = Math.max(0, Math.min(9, progress));

                // Use the exact same destroy-stage decal pipeline as vanilla's
                // LevelRenderer block-breaking overlay (the plasma cutter path).
                // The old hand-built cube used a generic crumbling render type and
                // bypassed the vanilla SheetedDecalTextureGenerator, which made
                // the crack texture invisible on many Sable plot blocks.
                PoseStack crackPoseStack = new PoseStack();
                Matrix4f subLevelTransform = clientSubLevel.getRenderData()
                        .getTransformation(cam.x, cam.y, cam.z);
                crackPoseStack.last().pose().mul(subLevelTransform);
                crackPoseStack.last().normal().mul(subLevelTransform.normal(new Matrix3f()));
                // Sable's chunk renderer applies the inverse rotation-point offset
                // (getChunkOffset) before applying renderPose. Applying only the
                // pose matrix leaves overlays displaced by the submarine's pivot,
                // often far outside the visible structure. Match Sable's block
                // vertex transform exactly for the vanilla destroy-stage decal.
                var plotOffset = clientSubLevel.getRenderData().getChunkOffset();
                crackPoseStack.translate(key.x() + plotOffset.x,
                        key.y() + plotOffset.y, key.z() + plotOffset.z);

                VertexConsumer stageConsumer = buffer.getBuffer(ModelBakery.DESTROY_TYPES.get(progress));
                VertexConsumer decalConsumer = new SheetedDecalTextureGenerator(
                        stageConsumer, crackPoseStack.last(), 1.0F);
                // BlockRenderDispatcher expects a BlockAndTintGetter, not LevelChunk.
                // The root ClientLevel supplies tint/lighting context while the state
                // and position above come from Sable's local plot chunk.
                mc.getBlockRenderer().renderBreakingTexture(
                        state, localPos, mc.level, crackPoseStack, decalConsumer, ModelData.EMPTY);
            }
        }

        renderWeldOutline(mc, cam, buffer);
        buffer.endBatch();
    }

    private static void renderWeldOutline(Minecraft mc, Vec3 camera, MultiBufferSource.BufferSource buffer) {
        if (mc.player == null || mc.level == null) {
            clientWeldTrace.clear();
            clientWeldAssembly = "";
            return;
        }
        var held = mc.player.getMainHandItem().getItem();
        boolean rightUseDown = mc.options.keyUse.isDown();
        boolean welding = held instanceof WeldingTorchItem
                && (WeldingTorchItem.isOn(mc.player.getMainHandItem()) || rightUseDown);
        boolean cutting = held instanceof PlasmaCutterItem
                && (PlasmaCutterItem.isOn(mc.player.getMainHandItem()) || rightUseDown);
        if (!welding && !cutting) {
            clientWeldTrace.clear();
            clientWeldAssembly = "";
            return;
        }
        SubLevelRaycast.Hit subHit = SubLevelRaycast.trace(
                mc.level, mc.player.getEyePosition(), mc.player.getLookAngle(), 6.0D,
                state -> !state.isAir()
        );

        double vanillaDistance = mc.hitResult instanceof BlockHitResult hit
                ? mc.player.getEyePosition().distanceTo(hit.getLocation()) : Double.MAX_VALUE;

        SubLevel subLevel = null;
        BlockPos targetPos = null;
        BlockState targetState = null;
        if (subHit != null && (subHit.distance() <= vanillaDistance + 0.20D
                || WeldGeometry.isEligible(subHit.state()))) {
            subLevel = subHit.subLevel();
            targetPos = subHit.localPos();
            targetState = subHit.state();
            if (!WeldGeometry.isEligible(targetState)) return;
        } else if (mc.hitResult instanceof BlockHitResult hit) {
            targetPos = hit.getBlockPos();
            targetState = mc.level.getBlockState(targetPos);
        }

        if (targetPos == null) return;
        var blocks = WeldGeometry.findAssembly(mc.level, subLevel, targetPos);
        if (blocks.isEmpty()) return;

        BlockPos assemblyAnchor = blocks.stream().min(BlockPos::compareTo).orElse(targetPos);
        String key = (subLevel == null ? "world" : subLevel.getUniqueId().toString()) + ":"
                + assemblyAnchor.asLong() + ":" + welding;
        if (!key.equals(clientWeldAssembly)) {
            clientWeldAssembly = key;
            clientWeldTrace.clear();
        }

        Vec3 eye = subLevel == null ? mc.player.getEyePosition()
                : subLevel.logicalPose().transformPositionInverse(mc.player.getEyePosition());
        AABB box = WeldGeometry.bounds(mc.level, subLevel, blocks);
        // Select the actual outer panel face from the player's current local-space
        // viewing position. Raycast face directions can be transformed differently
        // by moving Sable plots; the eye-based face is stable in both world and plots.
        Vec3[][] localEdges = WeldGeometry.visibleFaceEdges(box, eye);
        Vec3 rayEnd = subLevel == null
                ? eye.add(mc.player.getLookAngle().scale(6.0D))
                : subLevel.logicalPose().transformPositionInverse(
                        mc.player.getEyePosition().add(mc.player.getLookAngle().scale(6.0D)));

        boolean tracing = rightUseDown;
        final int samples = 12;
        // Match Sable's interpolated render transform. The logical pose used for
        // selection can be a tick behind the pose used to draw the submarine; using
        // it for the outline makes the trace drift away from doors/trapdoors.
        PoseStack outlinePoseStack = new PoseStack();
        boolean transformedSubLevel = subLevel instanceof ClientSubLevel;
        Vec3 renderLocalOffset = Vec3.ZERO;
        if (transformedSubLevel) {
            ClientSubLevel clientSubLevel = (ClientSubLevel) subLevel;
            Matrix4f transform = clientSubLevel.getRenderData()
                    .getTransformation(camera.x, camera.y, camera.z);
            outlinePoseStack.last().pose().mul(transform);
            outlinePoseStack.last().normal().mul(transform.normal(new Matrix3f()));
            // Sub-level geometry is rendered relative to its rotation point.
            // Ray/trace math above stays in logical plot coordinates; only the
            // final vertices are shifted into the same local frame as Sable's mesh.
            var plotOffset = clientSubLevel.getRenderData().getChunkOffset();
            renderLocalOffset = new Vec3(plotOffset.x, plotOffset.y, plotOffset.z);
        } else {
            outlinePoseStack.translate(-camera.x, -camera.y, -camera.z);
        }
        Matrix4f matrix = outlinePoseStack.last().pose();
        com.mojang.blaze3d.systems.RenderSystem.lineWidth(4.0F);
        for (int edge = 0; edge < localEdges.length; edge++) {
            Vec3 a = localEdges[edge][0], b = localEdges[edge][1];
            for (int sample = 0; sample < samples; sample++) {
                double t0 = (double) sample / samples;
                double t1 = (double) (sample + 1) / samples;
                Vec3 p0 = a.lerp(b, t0);
                Vec3 p1 = a.lerp(b, t1);
                Vec3 mid = p0.lerp(p1, 0.5);
                if (tracing && distanceToSegmentSqr(mid, eye, rayEnd) <= 0.40D * 0.40D) {
                    clientWeldTrace.set(edge * samples + sample);
                }
                int color = clientWeldTrace.get(edge * samples + sample)
                        ? (welding ? 0xFF35E66B : 0xFFFF8B35) : 0xF0FFFFFF;
                // For sub-level doors, the pose matrix above already transforms
                // local coordinates into camera-relative world coordinates.
                VertexConsumer lines = buffer.getBuffer(RenderType.lines());
                Vec3 drawP0 = p0.add(renderLocalOffset);
                Vec3 drawP1 = p1.add(renderLocalOffset);
                lines.addVertex(matrix, (float) drawP0.x, (float) drawP0.y, (float) drawP0.z)
                        .setColor((color >> 16) & 255, (color >> 8) & 255, color & 255, (color >>> 24) & 255).setNormal(0, 1, 0);
                lines.addVertex(matrix, (float) drawP1.x, (float) drawP1.y, (float) drawP1.z)
                        .setColor((color >> 16) & 255, (color >> 8) & 255, color & 255, (color >>> 24) & 255).setNormal(0, 1, 0);
            }
        }
        com.mojang.blaze3d.systems.RenderSystem.lineWidth(1.0F);
    }

    private static double distanceToSegmentSqr(Vec3 point, Vec3 start, Vec3 end) {
        Vec3 segment = end.subtract(start);
        double lengthSqr = segment.lengthSqr();
        if (lengthSqr < 1.0E-9) return point.distanceToSqr(start);
        double t = Math.max(0.0, Math.min(1.0, point.subtract(start).dot(segment) / lengthSqr));
        return point.distanceToSqr(start.add(segment.scale(t)));
    }

    private static SubLevel getSubLevel(Level level, UUID id) {
        SubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) return null;
        for (SubLevel sl : container.getAllSubLevels()) {
            if (!sl.isRemoved() && id.equals(sl.getUniqueId())) return sl;
        }
        return null;
    }

    @SubscribeEvent
    public static void onRenderGui(RenderGuiEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (player == null || mc.screen != null) return;
        GuiGraphics gfx = event.getGuiGraphics();
        int screenW = mc.getWindow().getGuiScaledWidth();
        int screenH = mc.getWindow().getGuiScaledHeight();
        if (repairNoticeTicks > 0) {
            gfx.drawCenteredString(mc.font, "HP блока: " + repairNoticeHp + " / " + repairNoticeMaxHp,
                    screenW / 2, screenH / 2 + 22, 0xFFFFFFFF);
        }
        if ((!GoggleHelper.isWearingGoggles(player) && RECENTLY_REPAIRED.isEmpty()) || LABELS.isEmpty()) return;

        Camera camera = mc.gameRenderer.getMainCamera();
        Vec3 cam = camera.getPosition();

        Quaternionf camRot = camera.rotation();
        Matrix4f view = new Matrix4f();
        view.rotate(camRot.conjugate(new Quaternionf()));
        view.translate((float) -cam.x, (float) -cam.y, (float) -cam.z);

        Matrix4f projection = mc.gameRenderer.getProjectionMatrix(mc.options.fov().get());

        LABELS.sort((a, b) -> Double.compare(b.distSq, a.distSq));

        for (Label l : LABELS) {
            Vector4f p = new Vector4f((float) l.x, (float) l.y, (float) l.z, 1.0f);
            p.mul(view);
            if (p.z() >= 0) continue;
            p.mul(projection);
            if (p.w() <= 0) continue;

            float ndcX = p.x() / p.w();
            float ndcY = p.y() / p.w();
            if (ndcX < -1.05f || ndcX > 1.05f || ndcY < -1.05f || ndcY > 1.05f) continue;

            float screenX = (ndcX + 1.0f) * 0.5f * screenW;
            float screenY = (1.0f - ndcY) * 0.5f * screenH;

            int startX = Math.round(screenX - TOTAL_W / 2f);
            int startY = Math.round(screenY);

            gfx.drawString(mc.font, l.hp + " / " + l.maxHp + " HP", startX, startY - 11, 0xFFFFFFFF, false);
            gfx.fill(startX - 2, startY - 2, startX + TOTAL_W + 2, startY + BLOCK_H + 2, BG);
            gfx.fill(startX - 1, startY - 1, startX + TOTAL_W + 1, startY + BLOCK_H + 1, BORDER);

            float hpPerBlock = l.maxHp / (float) BLOCKS;

            for (int i = 0; i < BLOCKS; i++) {
                int x0 = startX + i * (BLOCK_W + GAP);
                int x1 = x0 + BLOCK_W;

                gfx.fill(x0, startY, x1, startY + BLOCK_H, RED);

                float hpInBlock = l.hp - i * hpPerBlock;
                if (hpInBlock <= 0) continue;
                if (hpInBlock > hpPerBlock) hpInBlock = hpPerBlock;

                float frac = hpInBlock / hpPerBlock;
                int limeWidth = Math.round(BLOCK_W * frac);
                if (limeWidth > 0) {
                    gfx.fill(x0, startY, x0 + limeWidth, startY + BLOCK_H, LIME);
                }
            }
        }
    }

    private static void rescan(Player player) {
        LABELS.clear();

        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;

        // Clean stale entries for every player, not only players wearing Engineer's Goggles.
        var stale = new ArrayList<BlockHealthClientData.Key>();
        for (var key : BlockHealthClientData.getAll().keySet()) {
            BlockState state = SableMobBreakerClient.getBlockStateAt(key.subLevelId(), key.x(), key.y(), key.z());
            // A null state means the moving plot chunk is not currently exposed
            // by the client container, not that the damaged block disappeared.
            // Keep its HP entry so the crack overlay can still render from synced data.
            if (state != null && (state.isAir()
                    || state.is(com.FrogPlay.sablemobbreaker.block.ModBlocks.BROKEN_BLOCK.get()))) {
                stale.add(key);
            }
        }
        for (var key : stale) {
            BlockHealthClientData.remove(key);
        }

        boolean wearingGoggles = GoggleHelper.isWearingGoggles(player);
        if (!wearingGoggles && RECENTLY_REPAIRED.isEmpty()) return;

        double radiusSq = RADIUS * RADIUS;
        for (var e : BlockHealthClientData.getAll().entrySet()) {
            var key = e.getKey();
            var entry = e.getValue();
            if (!wearingGoggles && !RECENTLY_REPAIRED.containsKey(key)) continue;
            if (entry.hp() >= entry.maxHp()) continue;

            Vec3 wp = SableMobBreakerClient.getBlockWorldPos(key.subLevelId(), key.x(), key.y(), key.z());
            if (wp == null) continue;

            double dSq = wp.distanceToSqr(player.position());
            if (dSq > radiusSq) continue;

            LABELS.add(new Label(wp.x, wp.y + 0.5, wp.z, entry.hp(), entry.maxHp(), dSq));
        }
    }

    @SubscribeEvent
    public static void onInteraction(InputEvent.InteractionKeyMappingTriggered event) {
        if (event.isAttack()) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player != null) {
                var item = mc.player.getMainHandItem().getItem();
                if (item instanceof WeldingTorchItem) {
                    event.setCanceled(true);
                } else if (item instanceof PlasmaCutterItem && !(mc.hitResult instanceof net.minecraft.world.phys.EntityHitResult)) {
                    event.setCanceled(true);
                }
            }
        }
    }
}