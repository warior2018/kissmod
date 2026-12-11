package com.daniil.kissmod.client;

import com.daniil.kissmod.KissMod;
import com.daniil.kissmod.KissTimeline;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

import java.util.Locale;

/** Рисует: затемнение с «конусом», подсказку у прицела и кино-эффекты катсцены. */
public final class KissHud {
    private KissHud() {}

    private static final ResourceLocation VIGNETTE = KissMod.id("dynamic/vignette");
    private static boolean vignetteReady;

    public static void render(GuiGraphics g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        float pt = delta.getGameTimeDeltaPartialTick(true);

        Cutscene cs = ClientKissState.cutscene;
        if (cs != null) {
            renderCutscene(g, cs, pt);
            return;
        }
        if (ClientKissState.meLying()) {
            hint(g, mc.font, g.guiWidth() / 2, g.guiHeight() - 72, Component.translatable("kissmod.hud.get_up"), mc.options.keyShift);
        }
        if (ClientKissState.targeting) renderTargeting(g, mc, pt);
        if (ClientKissState.patTargeting) renderPatTargeting(g, mc);
        if (ClientKissState.offer != null) renderOffer(g, mc, ClientKissState.offer, pt);
    }

    // ---------- Y: конус поцелуя ----------
    private static void renderTargeting(GuiGraphics g, Minecraft mc, float pt) {
        int cx = g.guiWidth() / 2, h = g.guiHeight();
        hint(g, mc.font, cx, h - 70, Component.translatable("kissmod.hud.targeting"));
        hint(g, mc.font, cx, h - 56, Component.translatable("kissmod.hud.in_cone", ClientKissState.coneTargets.size()));
    }

    // ---------- I: поглаживание ----------
    private static void renderPatTargeting(GuiGraphics g, Minecraft mc) {
        int cx = g.guiWidth() / 2, h = g.guiHeight();
        long left = ClientKissState.patCooldownUntil - ClientKissState.clientTicks;
        if (left > 0 && !mc.player.isCreative()) hint(g, mc.font, cx, h - 84, Component.translatable("kissmod.hud.pat_cooldown", (left + 19) / 20));
        net.minecraft.world.entity.Entity t = ClientKissState.patTarget == -1 || mc.level == null
                ? null : mc.level.getEntity(ClientKissState.patTarget);
        if (t == null) hint(g, mc.font, cx, h - 70, Component.translatable("kissmod.hud.pat_none"));
        else {
            // что выйдет — зависит от предмета в руке
            net.minecraft.world.item.ItemStack hand = mc.player.getMainHandItem();
            Component line = switch (com.daniil.kissmod.KissVariant.actionFor(hand)) {
                case FLOWER, FLOWER_KISS -> Component.translatable("kissmod.hud.flower_target", t.getName());
                case SNOW -> Component.translatable("kissmod.hud.snow_target", t.getName());
                case FOOD_JOY, FOOD_FEED, FOOD_HAND, FOOD_BAD -> Component.translatable("kissmod.hud.food_target", hand.getHoverName(), t.getName());
                case GIVE -> Component.translatable("kissmod.hud.give_target", hand.getHoverName(), t.getName());
                default -> Component.translatable("kissmod.hud.pat_target", t.getName());
            };
            hint(g, mc.font, cx, h - 70, line, mc.options.keyAttack);
        }
        com.daniil.kissmod.KissVariant self = com.daniil.kissmod.KissVariant.selfFor(mc.player.getMainHandItem());
        if (self != null) {
            hint(g, mc.font, cx, h - 56, Component.translatable(self == com.daniil.kissmod.KissVariant.SELF_DRINK
                    ? "kissmod.hud.self_drink" : "kissmod.hud.self_eat"), mc.options.keyPickItem);
        }
    }

    // ---------- приглашение у прицела ----------
    private static void renderOffer(GuiGraphics g, Minecraft mc, ClientKissState.Offer o, float pt) {
        Component text = ClientKissState.targeting
                ? Component.translatable("kissmod.hud.look_at", o.name())   // конус уже включён — осталось посмотреть
                : Component.translatable("kissmod.hud.offer", o.name());
        int x = g.guiWidth() / 2 + 14, y = g.guiHeight() / 2 + 6;
        if (ClientKissState.targeting) hintAt(g, mc.font, x, y, text);
        else hintAt(g, mc.font, x, y, text, KissClient.KISS_KEY);
    }

    // ---------- кино-эффекты ----------
    private static void renderCutscene(GuiGraphics g, Cutscene cs, float pt) {
        int w = g.guiWidth(), h = g.guiHeight();
        double e = cs.elapsed(pt);
        KissTimeline.Timing tm = cs.tm;

        if (e >= tm.shot1Start() && e < tm.shot2End()) {
            float flicker = 0.55F + 0.03F * Mth.sin((float) e * 2.1F); // чуть «живая» виньетка, как плёнка
            int vw = (int) (w * 1.5), vh = (int) (h * 1.6);
            blitVignette(g, (w - vw) / 2, (h - vh) / 2, vw, vh, flicker);
            g.fill(0, 0, w, h, 0x14FF5F9E); // тёплый розовый оттенок
        }

        double bars = smooth((e - tm.shot1Start()) / 12.0) * smooth((tm.total() - e) / 8.0);
        int bh = (int) Math.round(h * 0.11 * bars);
        if (bh > 0) {
            g.fill(0, 0, w, bh, 0xFF000000);
            g.fill(0, h - bh, w, h, 0xFF000000);
        }

        float black = blackAlpha(e, cs);
        if (black > 0.001F) g.fill(0, 0, w, h, ((int) (black * 255.0F)) << 24);

        if (e > tm.shot1Start() && e < tm.fadeOutStart()) renderSkip(g, pt, cs);
    }

    /** Пропуск: заполняющийся круг, когда держат оба; подсказки, когда держит один. */
    /** Пропуск: без текста — только значок Shift справа внизу; кольцо заполняется, когда держат. */
    private static void renderSkip(GuiGraphics g, float pt, Cutscene cs) {
        Minecraft mc = Minecraft.getInstance();
        Font font = mc.font;
        net.minecraft.client.KeyMapping shift = mc.options.keyShift;
        int bw = badgeWidth(font, shift);
        int x = g.guiWidth() - bw - 14, y = g.guiHeight() - 26;
        int cx = x + bw / 2, cy = y + KEY_H / 2;

        boolean me = ClientKissState.skipMeHolds || shift.isDown();
        if (cs.variant.isSelf() && mc.player != null && mc.player.getId() != cs.initiatorId) {
            // зритель «на себя»: выходит сам
            if (shift.isDown()) {
                float p = (ClientKissState.localSkipTicks + pt) / KissTimeline.SKIP_HOLD_TICKS;
                int r = bw / 2 + 6;
                ring(g, cx, cy, r, 1.0F, 0x44FFFFFF);
                ring(g, cx, cy, r, Mth.clamp(p, 0.0F, 1.0F), 0xFFFF9AD5);
            }
            badge(g, font, x, y, shift);
            return;
        }
        boolean partner = ClientKissState.skipPartnerHolds || partnerIsBot(mc);
        boolean solo = cs.variant.isAction() || cs.variant.isSelf(); // действия по I и «на себя» — пропускает сам
        boolean filling = solo ? (me || ClientKissState.skipPartnerHolds) : (me && partner);

        if (filling) {
            float p = (ClientKissState.skipProgress + (ClientKissState.skipProgress > 0 ? pt : 0.0F)) / KissTimeline.SKIP_HOLD_TICKS;
            int r = bw / 2 + 6;
            ring(g, cx, cy, r, 1.0F, 0x44FFFFFF);
            ring(g, cx, cy, r, Mth.clamp(p, 0.0F, 1.0F), 0xFFFF9AD5);
        } else if (ClientKissState.skipPartnerHolds && !me) {
            // партнёр хочет пропустить — значок мягко пульсирует
            float pulse = 0.5F + 0.5F * Mth.sin((ClientKissState.clientTicks + pt) * 0.35F);
            int alpha = (int) (90 + 140 * pulse);
            g.renderOutline(x - 2, y - 3, bw + 4, KEY_H + 6, (alpha << 24) | 0xFF9AD5);
        }
        badge(g, font, x, y, shift);
    }

    // ---------- подсказки: белый текст + розовые значки клавиш в конце ----------
    private static final int KEY_H = 13;

    /** Подсказка по центру cx. */
    public static void hint(GuiGraphics g, Font font, int cx, int y, Component text, net.minecraft.client.KeyMapping... keys) {
        int total = font.width(text);
        for (net.minecraft.client.KeyMapping k : keys) total += 4 + badgeWidth(font, k);
        hintAt(g, font, cx - total / 2, y, text, keys);
    }

    /** Подсказка от левого края x. */
    public static void hintAt(GuiGraphics g, Font font, int x, int y, Component text, net.minecraft.client.KeyMapping... keys) {
        g.drawString(font, text, x, y + 2, 0xFFFFFFFF, true);
        int bx = x + font.width(text);
        for (net.minecraft.client.KeyMapping k : keys) {
            bx += 4;
            bx += badge(g, font, bx, y - 1, k);
        }
    }

    private static Component keyLabel(net.minecraft.client.KeyMapping k) {
        String label = k.isUnbound()
                ? Component.translatable("kissmod.key.unbound").getString()
                : k.getTranslatedKeyMessage().getString().toUpperCase(java.util.Locale.ROOT);
        return Component.literal(label).withStyle(net.minecraft.ChatFormatting.BOLD);
    }

    private static int badgeWidth(Font font, net.minecraft.client.KeyMapping k) {
        return Math.max(KEY_H, font.width(keyLabel(k)) + 8);
    }

    /** Скруглённая «клавиша»: розовая с белой жирной буквой. Возвращает ширину. */
    private static int badge(GuiGraphics g, Font font, int x, int y, net.minecraft.client.KeyMapping k) {
        Component label = keyLabel(k);
        int w = badgeWidth(font, k), h = KEY_H;
        int edge = 0xFF9C2F66, body = 0xFFE8609E, light = 0xFFFFA6D2;
        // «толщина» клавиши снизу
        g.fill(x + 1, y + 2, x + w - 1, y + h + 1, edge);
        // тело со скруглёнными углами
        g.fill(x + 1, y, x + w - 1, y + h, body);
        g.fill(x, y + 1, x + w, y + h - 1, body);
        // светлый блик сверху
        g.fill(x + 2, y, x + w - 2, y + 1, light);
        g.drawString(font, label, x + (w - font.width(label)) / 2, y + 3, 0xFFFFFFFF, false);
        return w;
    }

    private static boolean partnerIsBot(Minecraft mc) {
        Cutscene cs = ClientKissState.cutscene;
        if (cs == null || mc.player == null || mc.level == null) return false;
        int other = mc.player.getId() == cs.initiatorId ? cs.targetId : cs.initiatorId;
        return mc.level.getEntity(other) instanceof com.daniil.kissmod.KissBot;
    }

    /** Кольцо из точек: доля part (0..1), по часовой стрелке от 12 часов. */
    private static void ring(GuiGraphics g, int cx, int cy, int r, float part, int color) {
        int dots = 40;
        int n = Math.round(dots * part);
        for (int i = 0; i < n; i++) {
            double ang = -Math.PI / 2 + Math.PI * 2 * i / dots;
            int x = cx + (int) Math.round(Math.cos(ang) * r);
            int y = cy + (int) Math.round(Math.sin(ang) * r);
            g.fill(x - 1, y - 1, x + 1, y + 1, color);
        }
    }

    private static float blackAlpha(double e, Cutscene cs) {
        KissTimeline.Timing tm = cs.tm;
        double a = 0.0;
        if (e < tm.shot1Start()) a = e / tm.shot1Start();
        else if (e < tm.shot1Start() + 8) a = 1.0 - (e - tm.shot1Start()) / 8.0;
        if (cs.variant.isSelf() && com.daniil.kissmod.KissTimeline.selfPlan(cs.seed).camVariant() == 2) {
            double cut = tm.shot1Start() + 0.5 * (tm.shot2End() - tm.shot1Start());
            a = Math.max(a, 1.0 - Math.abs(e - cut) / 4.0);                    // переход на общий план
        }
        if (cs.variant == com.daniil.kissmod.KissVariant.FOOD_FEED) {
            a = Math.max(a, 1.0 - Math.abs(e - KissTimeline.FEED_CUT) / 4.0); // вспышка на смене сцены
        }
        if (cs.variant == com.daniil.kissmod.KissVariant.ORBIT) {
            a = Math.max(a, 1.0 - Math.abs(e - tm.switchAt()) / 5.0); // короткий «провал» при смене ракурса
        }
        if (e >= tm.fadeOutStart() && e < tm.shot2End()) {
            a = Math.max(a, (e - tm.fadeOutStart()) / (tm.shot2End() - tm.fadeOutStart()));
        }
        if (e >= tm.shot2End()) {
            a = Math.max(a, 1.0 - (e - tm.shot2End()) / (tm.total() - tm.shot2End()));
        }
        return (float) Mth.clamp(a, 0.0, 1.0);
    }

    private static double smooth(double s) {
        s = Mth.clamp(s, 0.0, 1.0);
        return s * s * (3.0 - 2.0 * s);
    }

    // ---------- текстура виньетки (рисуем один раз в памяти) ----------
    private static void blitVignette(GuiGraphics g, int x, int y, int w, int h, float alpha) {
        ensureVignette();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, alpha);
        g.blit(VIGNETTE, x, y, w, h, 0.0F, 0.0F, 256, 256, 256, 256);
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        RenderSystem.disableBlend();
    }

    private static void ensureVignette() {
        if (vignetteReady) return;
        NativeImage img = new NativeImage(256, 256, false);
        for (int py = 0; py < 256; py++) {
            for (int px = 0; px < 256; px++) {
                double dx = (px + 0.5 - 128.0) / 128.0;
                double dy = (py + 0.5 - 128.0) / 128.0;
                double d = Math.sqrt(dx * dx + dy * dy);
                double a = smooth((d - 0.78) / 0.22);
                img.setPixelRGBA(px, py, ((int) (a * 255.0)) << 24); // чёрный с прозрачностью
            }
        }
        Minecraft.getInstance().getTextureManager().register(VIGNETTE, new DynamicTexture(img));
        vignetteReady = true;
    }
}
