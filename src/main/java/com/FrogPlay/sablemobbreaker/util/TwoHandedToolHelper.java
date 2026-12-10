package com.FrogPlay.sablemobbreaker.util;

import com.FrogPlay.sablemobbreaker.item.PlasmaCutterItem;
import com.FrogPlay.sablemobbreaker.item.WeldingTorchItem;
import net.minecraft.world.item.ItemStack;

/** Shared detection for the two full-size tools that require both hands. */
public final class TwoHandedToolHelper {
    private TwoHandedToolHelper() {}

    public static boolean isTwoHandedTool(ItemStack stack) {
        return stack != null && (stack.getItem() instanceof WeldingTorchItem
                || stack.getItem() instanceof PlasmaCutterItem);
    }
}
