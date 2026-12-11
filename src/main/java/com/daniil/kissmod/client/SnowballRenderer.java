package com.daniil.kissmod.client;

import com.daniil.kissmod.KissVariant;
import com.daniil.kissmod.SnowFlight;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4fStack;

import java.util.Map;

/** Рисует летящие снежки перестрелки — у всех, кто рядом (траектория та же, что считает сервер). */
public final class SnowballRenderer {
    private SnowballRenderer() {}

    private static final ItemStack SNOWBALL = new ItemStack(Items.SNOWBALL);
    /**
     * Свой буфер. Общий (mc.renderBuffers().bufferSource()) трогать нельзя: в нём в этот момент копятся
     * все сущности и блоки со своей отрисовкой (двери, сундуки) — если его сбросить с нашей матрицей,
     * они рисуются «не туда» и на кадр пропадают.
     */
    private static final MultiBufferSource.BufferSource OWN =
            MultiBufferSource.immediate(new com.mojang.blaze3d.vertex.ByteBufferBuilder(1536));

    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        float pt = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        Vec3 cam = event.getCamera().getPosition();
        MultiBufferSource.BufferSource buffers = OWN;
        boolean any = false;

        Matrix4fStack stack = RenderSystem.getModelViewStack();
        stack.pushMatrix();
        stack.identity();
        RenderSystem.applyModelViewMatrix();

        for (Map.Entry<Integer, ClientKissState.KissPose> en : ClientKissState.poses.entrySet()) {
            ClientKissState.KissPose pose = en.getValue();
            if (pose.variant() != KissVariant.SNOW || !pose.leader()) continue; // считаем один раз на пару
            Entity a = mc.level.getEntity(en.getKey()), b = mc.level.getEntity(pose.partnerId());
            if (a == null || b == null) continue;
            double e = (ClientKissState.clientTicks - pose.start()) + pt;
            int[][] plan = com.daniil.kissmod.KissTimeline.snowThrows(pose.seed(), pose.coverWho());
            for (int i = 0; i < plan.length; i++) {
                double s = (e - plan[i][0]) / SnowFlight.FLIGHT;
                if (s < 0 || s > 1) continue;
                SnowFlight.Flight f = SnowFlight.get(mc.level, pose.seed(), i, plan[i], pose.coverWho(),
                        a.position(), b.position(), pose.cover());
                if (f.blocked() && s > f.impactS()) continue; // уже разбился о стену
                Vec3 p = f.at(s);
                PoseStack ps = new PoseStack();
                ps.last().pose().mul(event.getModelViewMatrix());
                ps.translate(p.x - cam.x, p.y - cam.y, p.z - cam.z);
                ps.mulPose(Axis.YP.rotationDegrees((float) (e * 40.0)));
                ps.scale(0.5F, 0.5F, 0.5F);
                int light = LevelRenderer.getLightColor(mc.level, BlockPos.containing(p));
                mc.getItemRenderer().renderStatic(SNOWBALL, ItemDisplayContext.GROUND, light, OverlayTexture.NO_OVERLAY,
                        ps, buffers, mc.level, 0);
                any = true;
            }
        }
        if (any) buffers.endBatch();
        stack.popMatrix();
        RenderSystem.applyModelViewMatrix();
    }
}
