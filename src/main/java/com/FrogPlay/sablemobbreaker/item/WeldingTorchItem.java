package com.FrogPlay.sablemobbreaker.item;


import com.FrogPlay.sablemobbreaker.event.WeldingTorchHandler;
import com.FrogPlay.sablemobbreaker.menu.WeldingTorchMenu;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;


import com.FrogPlay.sablemobbreaker.client.geo.WeldingTorchGeoRenderer;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.world.item.ItemDisplayContext;
import software.bernie.geckolib.animatable.GeoItem;
import software.bernie.geckolib.animatable.SingletonGeoAnimatable;
import software.bernie.geckolib.animatable.client.GeoRenderProvider;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.PlayState;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.constant.DataTickets;
import software.bernie.geckolib.util.GeckoLibUtil;
import java.util.function.Consumer;

import java.util.List;

public class WeldingTorchItem extends Item implements GeoItem {

    private static final RawAnimation HOLD_ANIMATION = RawAnimation.begin().thenLoop("animation.sablemobbreaker.welding_torch.hold");
    private static final RawAnimation WORK_ANIMATION = RawAnimation.begin().thenLoop("animation.sablemobbreaker.welding_torch.work");
    private final AnimatableInstanceCache geoCache;

    public WeldingTorchItem(Properties properties) {
        super(properties);
        this.geoCache = GeckoLibUtil.createInstanceCache(this);
        SingletonGeoAnimatable.registerSyncedAnimatable(this);
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return this.geoCache;
    }

    @Override
    public boolean isPerspectiveAware() {
        return true;
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "tool_hold", 4, state -> {
            ItemDisplayContext perspective = state.getData(DataTickets.ITEM_RENDER_PERSPECTIVE);
            if (perspective != ItemDisplayContext.FIRST_PERSON_RIGHT_HAND
                    && perspective != ItemDisplayContext.FIRST_PERSON_LEFT_HAND
                    && perspective != ItemDisplayContext.THIRD_PERSON_RIGHT_HAND
                    && perspective != ItemDisplayContext.THIRD_PERSON_LEFT_HAND) {
                return PlayState.STOP;
            }
            ItemStack renderedStack = state.getData(DataTickets.ITEMSTACK);
            boolean working = renderedStack != null && WeldingTorchItem.isOn(renderedStack);
            return state.setAndContinue(working ? WORK_ANIMATION : HOLD_ANIMATION);
        }));
    }

    @Override
    public void createGeoRenderer(Consumer<GeoRenderProvider> consumer) {
        consumer.accept(new GeoRenderProvider() {
            private WeldingTorchGeoRenderer renderer;

            @Override
            public BlockEntityWithoutLevelRenderer getGeoItemRenderer() {
                if (this.renderer == null) this.renderer = new WeldingTorchGeoRenderer();
                return this.renderer;
            }
        });
    }


    @Override
    public InteractionResult useOn(UseOnContext context) {
        Player player = context.getPlayer();
        if (player == null || !player.isShiftKeyDown()) return InteractionResult.PASS;
        ItemStack stack = context.getItemInHand();
        if (!context.getLevel().isClientSide && player instanceof ServerPlayer serverPlayer) {
            serverPlayer.openMenu(new SimpleMenuProvider(
                    (id, inv, p) -> new WeldingTorchMenu(id, inv, stack),
                    Component.translatable("container.sablemobbreaker.welding_torch")
            ), (RegistryFriendlyByteBuf buf) -> ItemStack.STREAM_CODEC.encode(buf, stack));
        }
        return InteractionResult.sidedSuccess(context.getLevel().isClientSide);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!player.isShiftKeyDown()) {
            return InteractionResultHolder.pass(stack);
        }
        if (!level.isClientSide) {
            if (player instanceof ServerPlayer sp) {
                sp.openMenu(new SimpleMenuProvider(
                        (id, inv, p) -> new WeldingTorchMenu(id, inv, stack),
                        Component.translatable("container.sablemobbreaker.welding_torch")
                ), (RegistryFriendlyByteBuf buf) -> ItemStack.STREAM_CODEC.encode(buf, stack));
            }
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    @Override
    public boolean isBarVisible(ItemStack stack) {
        ItemStack bottle = getBottle(stack);
        return !bottle.isEmpty() && WeldingTorchHandler.getFuelAmount(bottle) > 0;
    }

    @Override
    public int getBarWidth(ItemStack stack) {
        int fuel = WeldingTorchHandler.getFuelAmount(getBottle(stack));
        return Math.max(0, Math.min(13, Math.round(13.0F * fuel / FuelTankItem.CAPACITY)));
    }

    @Override
    public int getBarColor(ItemStack stack) {
        ItemStack bottle = getBottle(stack);
        if (WeldingTorchHandler.isOxygenBottle(bottle)) return 0xFF0000;
        return 0x00AAFF;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        ItemStack bottle = getBottle(stack);

        if (isOn(stack)) {
            tooltip.add(Component.translatable("tooltip.sablemobbreaker.welding_torch.state.on").withStyle(ChatFormatting.GREEN));
        } else {
            tooltip.add(Component.translatable("tooltip.sablemobbreaker.welding_torch.state.off").withStyle(ChatFormatting.DARK_GRAY));
        }

        if (bottle.isEmpty()) {
            tooltip.add(Component.translatable("tooltip.sablemobbreaker.welding_torch.bottle.empty").withStyle(ChatFormatting.DARK_GRAY));
        } else {
            tooltip.add(Component.translatable("tooltip.sablemobbreaker.welding_torch.bottle.prefix")
                    .append(bottle.getHoverName().copy().withStyle(ChatFormatting.YELLOW))
                    .withStyle(ChatFormatting.GRAY));

            if (WeldingTorchHandler.isOxygenBottle(bottle)) {
                tooltip.add(Component.translatable("tooltip.sablemobbreaker.welding_torch.danger.oxygen").withStyle(ChatFormatting.RED));
            } else {
                int fuel = WeldingTorchHandler.getFuelAmount(bottle);
                tooltip.add(Component.translatable("tooltip.sablemobbreaker.welding_torch.fuel", fuel, FuelTankItem.CAPACITY)
                        .withStyle(fuel > 0 ? ChatFormatting.AQUA : ChatFormatting.DARK_GRAY));
                if (fuel > 0) {
                    tooltip.add(Component.literal(String.format("(%.0f%%)", (fuel * 100.0f) / FuelTankItem.CAPACITY))
                            .withStyle(ChatFormatting.GRAY));
                }
            }
        }

        super.appendHoverText(stack, context, tooltip, flag);
    }

    public static ItemStack getBottle(ItemStack torch) {
        CustomData customData = torch.get(DataComponents.CUSTOM_DATA);
        if (customData != null) {
            CompoundTag tag = customData.copyTag();
            if (tag.contains("Bottle")) {
                Tag bottleTag = tag.get("Bottle");
                if (bottleTag != null) {
                    return ItemStack.CODEC.parse(NbtOps.INSTANCE, bottleTag).result().orElse(ItemStack.EMPTY);
                }
            }
        }
        return ItemStack.EMPTY;
    }

    public static void setBottle(ItemStack torch, ItemStack bottle) {
        CompoundTag tag = torch.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        if (bottle.isEmpty()) {
            tag.remove("Bottle");
        } else {
            ItemStack.CODEC.encodeStart(NbtOps.INSTANCE, bottle).result().ifPresent(t -> tag.put("Bottle", t));
        }
        torch.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
    }

    public static boolean isOn(ItemStack torch) {
        CustomData data = torch.get(DataComponents.CUSTOM_DATA);
        return data != null && data.copyTag().getBoolean("IsOn");
    }

    public static void setOn(ItemStack torch, boolean on) {
        CompoundTag tag = torch.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        tag.putBoolean("IsOn", on);
        torch.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
    }

    public static int getFuse(ItemStack torch) {
        CustomData data = torch.get(DataComponents.CUSTOM_DATA);
        return data != null ? data.copyTag().getInt("Fuse") : 0;
    }

    public static void setFuse(ItemStack torch, int ticks) {
        CompoundTag tag = torch.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        tag.putInt("Fuse", ticks);
        torch.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
    }
}