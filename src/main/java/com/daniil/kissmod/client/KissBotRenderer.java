package com.daniil.kissmod.client;

import com.daniil.kissmod.KissBot;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.HumanoidMobRenderer;
import net.minecraft.resources.ResourceLocation;

/** KissBot рисуется как обычный Стив. */
public class KissBotRenderer extends HumanoidMobRenderer<KissBot, PlayerModel<KissBot>> {
    private static final ResourceLocation STEVE = ResourceLocation.withDefaultNamespace("textures/entity/player/wide/steve.png");

    public KissBotRenderer(EntityRendererProvider.Context ctx) {
        super(ctx, new PlayerModel<>(ctx.bakeLayer(ModelLayers.PLAYER), false), 0.5F);
        this.addLayer(new BlushLayer<>(this));
    }

    @Override
    public ResourceLocation getTextureLocation(KissBot entity) {
        return STEVE;
    }
}
