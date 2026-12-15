package com.FrogPlay.sablemobbreaker.client.geo;

import com.FrogPlay.sablemobbreaker.SableMobBreaker;
import com.FrogPlay.sablemobbreaker.item.PlasmaCutterItem;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.GeoModel;

public final class PlasmaCutterGeoModel extends GeoModel<PlasmaCutterItem> {
    private static final ResourceLocation MODEL = ResourceLocation.fromNamespaceAndPath(SableMobBreaker.MOD_ID, "geo/item/plasma_cutter.geo.json");
    private static final ResourceLocation TEXTURE = ResourceLocation.fromNamespaceAndPath(SableMobBreaker.MOD_ID, "textures/item/plasma_cutter.png");
    private static final ResourceLocation ANIMATION = ResourceLocation.fromNamespaceAndPath(SableMobBreaker.MOD_ID, "animations/item/plasma_cutter.animation.json");

    @Override public ResourceLocation getModelResource(PlasmaCutterItem animatable) { return MODEL; }
    @Override public ResourceLocation getTextureResource(PlasmaCutterItem animatable) { return TEXTURE; }
    @Override public ResourceLocation getAnimationResource(PlasmaCutterItem animatable) { return ANIMATION; }
}
