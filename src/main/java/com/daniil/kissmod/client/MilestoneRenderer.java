package com.daniil.kissmod.client;

import com.daniil.kissmod.net.KissMilestonePayload;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.network.chat.Component;
import net.minecraft.ChatFormatting;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4fStack;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/** Число поцелуев над парой на юбилеях (10 — над головами, 50/100 — большое, высоко, видно издалека). */
public final class MilestoneRenderer {
    private MilestoneRenderer() {}

    private record Mark(int count, int tier, Vec3 pos, long start, int show, int until) {}

    private static final List<Mark> MARKS = new ArrayList<>();
    private static final MultiBufferSource.BufferSource OWN =
            MultiBufferSource.immediate(new com.mojang.blaze3d.vertex.ByteBufferBuilder(1024));

    public static void onMilestone(KissMilestonePayload p) {
        MARKS.add(new Mark(p.count(), p.tier(), new Vec3(p.x(), p.y(), p.z()), ClientKissState.clientTicks, p.show(), p.until()));
    }

    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) { MARKS.clear(); return; }
        if (MARKS.isEmpty()) return;
        float pt = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        Vec3 cam = event.getCamera().getPosition();
        Font font = mc.font;
        boolean any = false;

        Matrix4fStack stack = RenderSystem.getModelViewStack();
        stack.pushMatrix();
        stack.identity();
        RenderSystem.applyModelViewMatrix();

        Iterator<Mark> it = MARKS.iterator();
        while (it.hasNext()) {
            Mark m = it.next();
            double e = (ClientKissState.clientTicks - m.start()) + pt;
            if (e > m.until() + 20) { it.remove(); continue; }
            if (e < m.show()) continue;
            float in = (float) Mth.clamp((e - m.show()) / 10.0, 0.0, 1.0);
            float out = (float) Mth.clamp((m.until() + 20 - e) / 20.0, 0.0, 1.0);
            float pop = in < 1 ? 1.0F + 0.25F * Mth.sin(in * Mth.PI) : 1.0F;          // «выпрыгивает»
            float bob = Mth.sin((float) e * 0.08F) * 0.06F;
            double h = m.tier() >= 4 ? 6.2 : m.tier() == 3 ? 5.2 : 2.6;
            float size = m.tier() >= 4 ? 0.13F : m.tier() == 3 ? 0.10F : 0.035F;
            Vec3 p = m.pos().add(0, h + bob, 0);

            PoseStack ps = new PoseStack();
            ps.last().pose().mul(event.getModelViewMatrix());
            ps.translate(p.x - cam.x, p.y - cam.y, p.z - cam.z);
            ps.mulPose(event.getCamera().rotation());
            float s = size * in * pop;
            ps.scale(s, -s, s);
            Component text = Component.literal("❤ ").withStyle(ChatFormatting.RED)
                    .append(Component.literal(String.valueOf(m.count())).withStyle(ChatFormatting.LIGHT_PURPLE, ChatFormatting.BOLD))
                    .append(Component.literal(" ❤").withStyle(ChatFormatting.RED));
            int alpha = Math.max(16, (int) (255 * out));
            float x = -font.width(text) / 2.0F;
            font.drawInBatch(text, x, 0, (alpha << 24) | 0xFFFFFF, true, ps.last().pose(), OWN,
                    Font.DisplayMode.NORMAL, 0, 0xF000F0);
            any = true;
        }
        if (any) OWN.endBatch();
        stack.popMatrix();
        RenderSystem.applyModelViewMatrix();
    }
}
