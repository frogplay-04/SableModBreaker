package com.FrogPlay.sablemobbreaker.client;

import com.FrogPlay.sablemobbreaker.SableMobBreaker;
import com.FrogPlay.sablemobbreaker.item.TwoHandedGeoToolItem;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.GeoModel;

/** Resolves the correct GeckoLib geo, texture, and hold animation for each tool. */
public final class TwoHandedToolGeoModel extends GeoModel<TwoHandedGeoToolItem> {
    private final String assetId;

    public TwoHandedToolGeoModel(String assetId) {
        this.assetId = assetId;
    }

    @Override
    public ResourceLocation getModelResource(TwoHandedGeoToolItem animatable) {
        return ResourceLocation.fromNamespaceAndPath(
                SableMobBreaker.MOD_ID,
                "geckolib/models/item/" + this.assetId + ".geo.json"
        );
    }

    @Override
    public ResourceLocation getTextureResource(TwoHandedGeoToolItem animatable) {
        return ResourceLocation.fromNamespaceAndPath(
                SableMobBreaker.MOD_ID,
                "textures/item/" + this.assetId + ".png"
        );
    }

    @Override
    public ResourceLocation getAnimationResource(TwoHandedGeoToolItem animatable) {
        return ResourceLocation.fromNamespaceAndPath(
                SableMobBreaker.MOD_ID,
                "geckolib/animations/item/" + this.assetId + ".animation.json"
        );
    }
}
