package com.daniil.kissmod.client;

import com.daniil.kissmod.KissCone;
import com.daniil.kissmod.KissMod;
import com.daniil.kissmod.KissTimeline;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

import java.io.IOException;

/**
 * «Перевёрнутая тень» конуса (как в Deadlock): весь мир затемняется, кроме того, что попало в конус
 * (65°, 3.5 блока из середины груди). Шейдер по глубине каждого пикселя находит точку мира и проверяет,
 * внутри ли она конуса — поэтому граница света ложится по стенам и полу и обрезается ими.
 */
public final class ConeLight {
    private ConeLight() {}

    private static ShaderInstance shader;     // тень конуса
    private static ShaderInstance packShader; // глубина -> цветная текстура
    private static RenderTarget depthCopy;    // цветная текстура с упакованной глубиной

    /** Регистрируется на шине мода (KissClient). */
    public static void onRegisterShaders(RegisterShadersEvent event) {
        try {
            event.registerShader(new ShaderInstance(event.getResourceProvider(), KissMod.id("cone_shadow"),
                    DefaultVertexFormat.POSITION), s -> shader = s);
            event.registerShader(new ShaderInstance(event.getResourceProvider(), KissMod.id("depth_pack"),
                    DefaultVertexFormat.POSITION), s -> packShader = s);
        } catch (IOException e) {
            KissMod.LOGGER.error("kissmod: не удалось загрузить шейдер тени конуса", e);
        }
    }

    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL) return;
        if (!ClientKissState.anyCone() || ClientKissState.cutscene != null || shader == null || packShader == null) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null) return;

        float pt = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        float appear = Mth.clamp((ClientKissState.clientTicks - ClientKissState.targetingStart + pt) / 6.0F, 0.0F, 1.0F);

        // 1-й проход: глубину кадра шейдером перекладываем в обычную цветную текстуру.
        // (Прямое копирование глубины ломается, когда моды вроде Iris/Veil меняют её формат.)
        RenderTarget main = mc.getMainRenderTarget();
        if (depthCopy == null) {
            depthCopy = new TextureTarget(main.width, main.height, false, Minecraft.ON_OSX);
            depthCopy.setFilterMode(org.lwjgl.opengl.GL11.GL_NEAREST);
        } else if (depthCopy.width != main.width || depthCopy.height != main.height) {
            depthCopy.resize(main.width, main.height, Minecraft.ON_OSX);
            depthCopy.setFilterMode(org.lwjgl.opengl.GL11.GL_NEAREST);
        }
        RenderSystem.disableBlend();
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        depthCopy.bindWrite(true);
        packShader.setSampler("DepthSampler", main.getDepthTextureId());
        RenderSystem.setShader(() -> packShader);
        fullscreenQuad();
        main.bindWrite(true);

        Vec3 cam = event.getCamera().getPosition();
        Vec3 origin = KissCone.chest(player, pt).subtract(cam);
        Vec3 dir = player.getViewVector(pt).normalize();
        Matrix4f invViewProj = new Matrix4f(event.getProjectionMatrix()).mul(event.getModelViewMatrix()).invert();

        shader.safeGetUniform("InvViewProj").set(invViewProj);
        shader.safeGetUniform("ConeOrigin").set((float) origin.x, (float) origin.y, (float) origin.z);
        shader.safeGetUniform("ConeDir").set((float) dir.x, (float) dir.y, (float) dir.z);
        shader.safeGetUniform("CosHalf").set((float) Math.cos(Math.toRadians(KissTimeline.CONE_HALF_ANGLE)));
        shader.safeGetUniform("Range").set((float) KissTimeline.CONE_RANGE);
        shader.safeGetUniform("Darkness").set(0.62F * appear);
        shader.setSampler("DepthSampler", depthCopy.getColorTextureId());

        // 2-й проход: темним всё, что не в конусе
        RenderSystem.setShader(() -> shader);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        fullscreenQuad();

        RenderSystem.depthMask(true);
        RenderSystem.enableDepthTest();
        RenderSystem.disableBlend();
    }

    private static void fullscreenQuad() {
        BufferBuilder bb = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);
        bb.addVertex(-1.0F, -1.0F, 0.0F);
        bb.addVertex(1.0F, -1.0F, 0.0F);
        bb.addVertex(1.0F, 1.0F, 0.0F);
        bb.addVertex(-1.0F, 1.0F, 0.0F);
        MeshData mesh = bb.build();
        if (mesh != null) BufferUploader.drawWithShader(mesh);
    }
}
