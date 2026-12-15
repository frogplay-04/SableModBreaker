package com.FrogPlay.sablemobbreaker.client;

import com.FrogPlay.sablemobbreaker.util.TwoHandedToolHelper;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;

/** Marks the large tools as two-handed; the humanoid-model mixin supplies the grip pose. */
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
