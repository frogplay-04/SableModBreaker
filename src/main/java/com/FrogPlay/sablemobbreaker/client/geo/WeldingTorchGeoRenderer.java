package com.FrogPlay.sablemobbreaker.client.geo;

import com.FrogPlay.sablemobbreaker.item.WeldingTorchItem;
import software.bernie.geckolib.renderer.GeoItemRenderer;

public final class WeldingTorchGeoRenderer extends GeoItemRenderer<WeldingTorchItem> {
    public WeldingTorchGeoRenderer() { super(new WeldingTorchGeoModel()); }
}
