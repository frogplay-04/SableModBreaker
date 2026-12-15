package com.FrogPlay.sablemobbreaker.client.geo;

import com.FrogPlay.sablemobbreaker.item.PlasmaCutterItem;
import software.bernie.geckolib.renderer.GeoItemRenderer;

public final class PlasmaCutterGeoRenderer extends GeoItemRenderer<PlasmaCutterItem> {
    public PlasmaCutterGeoRenderer() { super(new PlasmaCutterGeoModel()); }
}
