package com.FrogPlay.sablemobbreaker.client;

import com.FrogPlay.sablemobbreaker.util.TwoHandedToolHelper;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;

/**
 * Uses NeoForge's supported item-arm pose hook. CROSSBOW_HOLD is a native
 * two-handed pose, so PlayerRenderer applies the pose to both arms in third person.
 */
public final class TwoHandedToolClientExtensions implements IClientItemExtensions {
    public static final TwoHandedToolClientExtensions INSTANCE = new TwoHandedToolClientExtensions();

    private TwoHandedToolClientExtensions() {
    }

    @Override
    public HumanoidModel.ArmPose getArmPose(LivingEntity entity, InteractionHand hand, ItemStack stack) {
        return TwoHandedToolHelper.isTwoHandedTool(stack)
                ? HumanoidModel.ArmPose.CROSSBOW_HOLD
                : null;
    }
}
