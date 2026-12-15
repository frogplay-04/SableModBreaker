package com.FrogPlay.sablemobbreaker.client.geo;

import com.FrogPlay.sablemobbreaker.SableMobBreaker;
import com.FrogPlay.sablemobbreaker.item.WeldingTorchItem;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.GeoModel;

public final class WeldingTorchGeoModel extends GeoModel<WeldingTorchItem> {
    private static final ResourceLocation MODEL = ResourceLocation.fromNamespaceAndPath(SableMobBreaker.MOD_ID, "geo/item/welding_torch.geo.json");
    private static final ResourceLocation TEXTURE = ResourceLocation.fromNamespaceAndPath(SableMobBreaker.MOD_ID, "textures/item/welding_torch.png");
    private static final ResourceLocation ANIMATION = ResourceLocation.fromNamespaceAndPath(SableMobBreaker.MOD_ID, "animations/item/welding_torch.animation.json");

    @Override public ResourceLocation getModelResource(WeldingTorchItem animatable) { return MODEL; }
    @Override public ResourceLocation getTextureResource(WeldingTorchItem animatable) { return TEXTURE; }
    @Override public ResourceLocation getAnimationResource(WeldingTorchItem animatable) { return ANIMATION; }
}
