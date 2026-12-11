package com.daniil.kissmod.client;

import com.daniil.kissmod.KissMod;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import org.joml.Matrix4f;

/** Аниме-румянец: розовые щёчки с косыми полосками «///», прикреплены к голове модели. */
public class BlushLayer<T extends LivingEntity, M extends HumanoidModel<T>> extends RenderLayer<T, M> {
    private static final ResourceLocation TEX = KissMod.id("textures/misc/blush.png");

    public BlushLayer(RenderLayerParent<T, M> parent) {
        super(parent);
    }

    @Override
    public void render(PoseStack ps, MultiBufferSource buffers, int light, T entity, float limbSwing, float limbSwingAmount,
                       float partialTick, float ageInTicks, float netHeadYaw, float headPitch) {
        float blush = ClientKissState.blush(entity, partialTick);
        if (blush <= 0.01F || entity.isInvisible()) return;
        ps.pushPose();
        getParentModel().head.translateAndRotate(ps);
        VertexConsumer vc = buffers.getBuffer(RenderType.entityTranslucent(TEX));
        PoseStack.Pose pose = ps.last();
        Matrix4f m = pose.pose();
        int alpha = (int) (255 * Math.min(1.0F, blush));
        float px = 1.0F / 16.0F;
        float z = -4.05F * px;                    // чуть перед лицом
        float y0 = -3.1F * px, y1 = -1.7F * px;   // под глазами
        for (int side = -1; side <= 1; side += 2) {
            float cx = side * 2.6F * px, hw = 1.6F * px;
            float x0 = cx - hw, x1 = cx + hw;
            vertex(vc, m, pose, x0, y1, z, 0, 1, alpha, light);
            vertex(vc, m, pose, x1, y1, z, 1, 1, alpha, light);
            vertex(vc, m, pose, x1, y0, z, 1, 0, alpha, light);
            vertex(vc, m, pose, x0, y0, z, 0, 0, alpha, light);
        }
        ps.popPose();
    }

    private static void vertex(VertexConsumer vc, Matrix4f m, PoseStack.Pose pose, float x, float y, float z,
                               float u, float v, int alpha, int light) {
        vc.addVertex(m, x, y, z).setColor(255, 255, 255, alpha).setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, 0.0F, 0.0F, -1.0F);
    }
}
