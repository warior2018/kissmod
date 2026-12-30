package com.daniil.kissmod.client;

import com.daniil.kissmod.net.KissLovePayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.*;

/**
 * Меню «Я тебя люблю» (клавиша U): список игроков на сервере, у каждого справа кнопка
 * «Отправить» (в первый раз) / «Напомнить» (если уже отправлял). Кулдаун 30 с — его же проверяет сервер.
 */
public class LoveScreen extends Screen {
    public static final long COOLDOWN_MS = 30_000;
    private static long cooldownUntil;                       // до какого момента кнопки выключены
    private static final Set<UUID> SENT = new HashSet<>();   // кому уже отправлял в этой игре

    private static final int ROWS = 8, ROW_H = 24, W = 260;
    private static final ResourceLocation HEART = ResourceLocation.withDefaultNamespace("hud/heart/full");
    private static final ResourceLocation HEART_EMPTY = ResourceLocation.withDefaultNamespace("hud/heart/container");
    private final List<PlayerInfo> players = new ArrayList<>();
    private final List<Button> sendButtons = new ArrayList<>();
    private int scroll;

    public LoveScreen() { super(Component.translatable("kissmod.love.title")); }

    public static void reset() { cooldownUntil = 0; SENT.clear(); }

    @Override
    protected void init() {
        Minecraft mc = Minecraft.getInstance();
        players.clear();
        if (mc.getConnection() != null && mc.player != null) {
            for (PlayerInfo p : mc.getConnection().getOnlinePlayers())
                if (!p.getProfile().getId().equals(mc.player.getUUID())) players.add(p);
        }
        players.sort(Comparator.comparing(p -> p.getProfile().getName().toLowerCase(Locale.ROOT)));
        scroll = Math.max(0, Math.min(scroll, players.size() - ROWS));
        rebuild();
    }

    private int left() { return (width - W) / 2; }
    private int top() { return Math.max(44, height / 2 - (Math.min(ROWS, Math.max(1, players.size())) * ROW_H) / 2); }

    private void rebuild() {
        clearWidgets();
        sendButtons.clear();
        int rows = Math.min(ROWS, players.size());
        for (int i = 0; i < rows; i++) {
            PlayerInfo p = players.get(scroll + i);
            UUID id = p.getProfile().getId();
            Button b = Button.builder(Component.translatable(SENT.contains(id) ? "kissmod.love.remind" : "kissmod.love.send"),
                            btn -> send(id))
                    .bounds(left() + W - 90, top() + i * ROW_H, 90, 20).build();
            sendButtons.add(addRenderableWidget(b));
        }
        int bottom = top() + Math.max(1, rows) * ROW_H + 8;
        addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> onClose())
                .bounds(width / 2 - 50, bottom, 100, 20).build());
    }

    private void send(UUID target) {
        if (System.currentTimeMillis() < cooldownUntil) return;
        PacketDistributor.sendToServer(new KissLovePayload(target));
        cooldownUntil = System.currentTimeMillis() + COOLDOWN_MS;
        SENT.add(target);
        onClose();
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        long left = cooldownUntil - System.currentTimeMillis();
        for (Button b : sendButtons) b.active = left <= 0;
        super.render(g, mouseX, mouseY, partialTick);
        int top = top();
        int ty = top - 30;
        g.drawCenteredString(font, title, width / 2, ty, 0xFFB0D8);
        // по бокам заголовка — пульсирующие сердечки
        float t = (System.currentTimeMillis() % 1200) / 1200f;
        float pulse = 1f + 0.15f * Mth.sin(t * Mth.TWO_PI);
        int tw = font.width(title);
        heart(g, width / 2 - tw / 2 - 14, ty - 1, pulse);
        heart(g, width / 2 + tw / 2 + 5, ty - 1, pulse);
        // ниточка из полных сердечек под заголовком — по ней бежит «волна»
        for (int i = -3; i <= 3; i++) {
            float wave = 0.85f + 0.2f * Mth.sin((t - i * 0.12f) * Mth.TWO_PI);
            heart(g, width / 2 - 4 + i * 11, ty + 11 + (i % 2 == 0 ? 0 : 1), wave);
        }
        if (left > 0) {
            g.drawCenteredString(font, Component.translatable("kissmod.love.wait", (left + 999) / 1000),
                    width / 2, top - 9, 0xFF88CC);
        }
        if (players.isEmpty()) {
            g.drawCenteredString(font, Component.translatable("kissmod.love.empty"), width / 2, top + 6, 0xA0A0A0);
            return;
        }
        int rows = Math.min(ROWS, players.size());
        for (int i = 0; i < rows; i++) {
            PlayerInfo p = players.get(scroll + i);
            int y = top + i * ROW_H;
            g.fill(left(), y, left() + W - 94, y + 20, 0x80000000);
            PlayerFaceRenderer.draw(g, p.getSkin(), left() + 2, y + 2, 16);
            g.drawString(font, p.getProfile().getName(), left() + 24, y + 6, 0xFFFFFF);
            if (SENT.contains(p.getProfile().getId())) heart(g, left() + W - 94 - 13, y + 5, 1f);   // полное — уже отправлял
            else g.blitSprite(HEART_EMPTY, left() + W - 94 - 13, y + 5, 9, 9);
        }
        if (players.size() > ROWS) {
            g.drawCenteredString(font, (scroll + 1) + "–" + (scroll + rows) + " / " + players.size(),
                    width / 2, top + rows * ROW_H + 32, 0x808080);
        }
    }

    /** Полное сердечко: как в ванильной полоске здоровья — сначала контур, сверху заливка. */
    private static void heart(GuiGraphics g, int x, int y, float scale) {
        g.pose().pushPose();
        g.pose().translate(x + 4.5f, y + 4.5f, 0);
        g.pose().scale(scale, scale, 1);
        g.blitSprite(HEART_EMPTY, -5, -5, 9, 9);
        g.blitSprite(HEART, -5, -5, 9, 9);
        g.pose().popPose();
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int max = Math.max(0, players.size() - ROWS);
        int next = Math.max(0, Math.min(max, scroll - (int) Math.signum(scrollY)));
        if (next != scroll) { scroll = next; rebuild(); }
        return true;
    }

    @Override
    public boolean isPauseScreen() { return false; }
}
