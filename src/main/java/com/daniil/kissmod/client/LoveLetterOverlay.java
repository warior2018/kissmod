package com.daniil.kissmod.client;

import com.daniil.kissmod.net.KissLetterPayload;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;

import java.util.ArrayDeque;

/**
 * Любовное письмо (меню U): конверт прилетает из правого нижнего угла по дуге, покачиваясь, раскрывается клапан,
 * поднимается листок с фразой и подписью, вокруг всплывают сердечки, потом всё плавно улетает вверх.
 * Конверт нарисован прямоугольниками — без своих текстур. Несколько писем подряд показываются по очереди.
 */
public final class LoveLetterOverlay {
    private LoveLetterOverlay() {}

    private record Letter(String sender, int phrase, boolean remind) {}
    private static final ArrayDeque<Letter> QUEUE = new ArrayDeque<>();
    private static Letter current;
    private static long start;
    private static boolean pageSound;

    private static final ResourceLocation HEART = ResourceLocation.withDefaultNamespace("hud/heart/full");
    private static final ResourceLocation HEART_BG = ResourceLocation.withDefaultNamespace("hud/heart/container");

    // тайминги, мс
    private static final int FLY = 750, OPEN = 350, RISE = 450, HOLD = 3800, OUT = 650;
    private static final int TOTAL = FLY + OPEN + RISE + HOLD + OUT;

    public static void onLetter(KissLetterPayload p) {
        QUEUE.add(new Letter(p.sender(), Math.floorMod(p.phrase(), 3), p.remind()));
    }

    public static void render(GuiGraphics g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) { QUEUE.clear(); current = null; return; }
        long now = System.currentTimeMillis();
        if (current == null) {
            if (QUEUE.isEmpty()) return;
            current = QUEUE.poll(); start = now; pageSound = false;
        }
        long t = now - start;
        if (t >= TOTAL) { current = null; return; }

        int w = g.guiWidth(), h = g.guiHeight();
        float cx = w / 2f, cy = h * 0.30f + 20;
        float x, y, rot, scale = 1f, alpha = 1f;
        if (t < FLY) {                                   // полёт по дуге с покачиванием
            float k = t / (float) FLY, e = 1 - (1 - k) * (1 - k) * (1 - k);
            float sx = w + 50, sy = h * 0.85f;
            x = Mth.lerp(e, sx, cx);
            y = Mth.lerp(e, sy, cy) - Mth.sin(e * Mth.PI) * h * 0.18f;
            rot = 28f * (1 - e) + 9f * Mth.sin(k * 14f) * (1 - e);
            scale = 0.45f + 0.55f * e;
        } else {
            x = cx; y = cy; rot = 0;
        }
        float open = Mth.clamp((t - FLY) / (float) OPEN, 0, 1);
        float rise = Mth.clamp((t - FLY - OPEN) / (float) RISE, 0, 1);
        rise = 1 - (1 - rise) * (1 - rise);
        long outAt = FLY + OPEN + RISE + HOLD;
        if (t > outAt) {                                 // улетает вверх и тает
            float k = (t - outAt) / (float) OUT;
            alpha = 1 - k; y -= 30 * k * k;
        }
        if (open > 0 && !pageSound) {
            pageSound = true;
            mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.BOOK_PAGE_TURN, 1.1f, 0.9f));
        }

        Font font = mc.font;
        Component line = Component.translatable("kissmod.love.letter." + (current.remind ? "remind." : "send.") + current.phrase);
        Component sign = Component.translatable("kissmod.love.letter.sign", current.sender);
        int textW = Math.max(font.width(line), font.width(sign));
        float paperW = Mth.lerp(rise, 56, Math.max(64, textW + 18));

        var pose = g.pose();
        pose.pushPose();
        pose.translate(x, y, 400);
        pose.mulPose(com.mojang.math.Axis.ZP.rotationDegrees(rot));
        pose.scale(scale, scale, 1);
        RenderSystem.enableBlend();

        int a = Math.max(5, (int) (alpha * 255)) << 24;
        float flapH = 22 * Mth.cos(open * Mth.PI);       // >0 — клапан закрыт (вниз), <0 — открыт (вверх)

        fill(g, -36, -23, 36, 23, a | 0xD9BFA5);          // задняя стенка
        fill(g, -35, -22, 35, 22, a | 0xE9D3BD);
        if (flapH < 0) flap(g, flapH, a);                // открытый клапан — позади листка

        // листок
        float pt = -18 - 30 * rise;
        fill(g, -paperW / 2, pt, paperW / 2, pt + 40, a | 0xCFC3B8);
        fill(g, -paperW / 2 + 1, pt + 1, paperW / 2 - 1, pt + 39, a | 0xFFFDF8);
        if (rise > 0.6f) {
            int ta = Math.max(5, (int) (alpha * Mth.clamp((rise - 0.6f) / 0.4f, 0, 1) * 255)) << 24;
            g.drawString(font, line, (int) (-font.width(line) / 2f), (int) pt + 5, ta | 0x7A2E55, false);
            g.drawString(font, sign, (int) (paperW / 2 - 6 - font.width(sign)), (int) pt + 17, ta | 0xA0607E, false);
        }

        // передний карман с «уголками» конверта
        fill(g, -36, -4, 36, 23, a | 0xD9BFA5);
        fill(g, -35, -3, 35, 22, a | 0xF3E2CF);
        for (int i = 0; i < 18; i++) {
            fill(g, -35 + i * 2, 21 - i, -33 + i * 2, 22 - i, a | 0xE0C7AE);
            fill(g, 33 - i * 2, 21 - i, 35 - i * 2, 22 - i, a | 0xE0C7AE);
        }
        if (flapH >= 0) {                                // закрытый клапан и сургучное сердечко
            flap(g, flapH, a);
            heart(g, 0, -23 + flapH * 0.8f, 1.3f, alpha);
        }
        pose.popPose();

        // сердечки всплывают вокруг раскрытого письма
        if (t > FLY + OPEN) {
            float k = (t - FLY - OPEN) / 1000f;
            for (int i = 0; i < 6; i++) {
                float ph = (k * 0.6f + i / 6f) % 1f;
                float hx = cx + (i % 2 == 0 ? -1 : 1) * (paperW / 2 + 10 + (i * 7) % 18) + 4 * Mth.sin(k * 3 + i);
                float hy = y - 10 - ph * 50;
                heart(g, hx, hy, 0.7f + 0.3f * Mth.sin(k * 5 + i), alpha * (1 - ph));
            }
        }
        g.setColor(1, 1, 1, 1);
    }

    private static void flap(GuiGraphics g, float flapH, int a) {
        int n = Math.max(1, Math.round(Math.abs(flapH)));
        int dir = flapH >= 0 ? 1 : -1;
        for (int j = 0; j < n; j++) {
            float half = 36 * (1 - j / (float) n);
            int yy = -23 + dir * j;
            fill(g, -half, yy, half, yy + 1, a | (j == n - 1 ? 0xC9AA8E : 0xDDBFA4));
        }
    }

    private static void heart(GuiGraphics g, float x, float y, float s, float alpha) {
        if (alpha <= 0.02f) return;
        var pose = g.pose();
        pose.pushPose();
        pose.translate(x, y, 401);
        pose.scale(s, s, 1);
        RenderSystem.enableBlend();
        g.setColor(1, 1, 1, alpha);
        g.blitSprite(HEART_BG, -5, -5, 9, 9);
        g.blitSprite(HEART, -5, -5, 9, 9);
        g.setColor(1, 1, 1, 1);
        pose.popPose();
    }

    private static void fill(GuiGraphics g, float x0, float y0, float x1, float y1, int argb) {
        var pose = g.pose();
        pose.pushPose();
        pose.translate(x0, y0, 0);
        pose.scale(x1 - x0, y1 - y0, 1);
        g.fill(0, 0, 1, 1, argb);
        pose.popPose();
    }
}
