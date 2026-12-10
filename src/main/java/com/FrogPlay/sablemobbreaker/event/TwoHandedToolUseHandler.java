package com.FrogPlay.sablemobbreaker.event;

import com.FrogPlay.sablemobbreaker.SableMobBreaker;
import com.FrogPlay.sablemobbreaker.util.TwoHandedToolHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/** Prevents using the off hand while a welding torch or plasma cutter occupies the main hand. */
@EventBusSubscriber(modid = SableMobBreaker.MOD_ID)
public final class TwoHandedToolUseHandler {
    private TwoHandedToolUseHandler() {}

    private static boolean shouldBlockOffHand(PlayerInteractEvent event) {
        return event.getHand() == InteractionHand.OFF_HAND
                && TwoHandedToolHelper.isTwoHandedTool(event.getEntity().getMainHandItem());
    }

    @SubscribeEvent
    public static void stopExistingOffHandUse(PlayerTickEvent.Pre event) {
        var player = event.getEntity();
        if (TwoHandedToolHelper.isTwoHandedTool(player.getMainHandItem())
                && player.isUsingItem()
                && player.getUsedItemHand() == InteractionHand.OFF_HAND) {
            player.stopUsingItem();
        }
    }

    @SubscribeEvent
    public static void onRightClickItem(PlayerInteractEvent.RightClickItem event) {
        if (!shouldBlockOffHand(event)) return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
    }

    @SubscribeEvent
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (!shouldBlockOffHand(event)) return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
    }

    @SubscribeEvent
    public static void onEntityInteract(PlayerInteractEvent.EntityInteract event) {
        if (shouldBlockOffHand(event)) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onEntityInteractSpecific(PlayerInteractEvent.EntityInteractSpecific event) {
        if (shouldBlockOffHand(event)) event.setCanceled(true);
    }
}
