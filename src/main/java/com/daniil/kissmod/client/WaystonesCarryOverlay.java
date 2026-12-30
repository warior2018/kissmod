package com.daniil.kissmod.client;

import com.daniil.kissmod.compat.WaystonesCarry;
import com.daniil.kissmod.net.KissCarryInfoPayload;
import net.blay09.mods.waystones.api.requirement.WarpRequirement;
import net.blay09.mods.waystones.client.gui.screen.WaystoneSelectionScreenBase;
import net.blay09.mods.waystones.client.gui.widget.WaystoneButton;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.ContainerEventHandler;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.event.ScreenEvent;

import java.lang.reflect.Field;
import java.util.List;

/**
 * Подменю справа от окна выбора камня Waystones: кто телепортируется вместе с тобой (Carry On) и хватает ли им опыта.
 * Цена берётся с камня под курсором; зелёный — хватает, красный — нет. Окно Waystones мы не меняем — только рисуем рядом.
 */
public final class WaystonesCarryOverlay {
    private WaystonesCarryOverlay() {}

    private static KissCarryInfoPayload info() { return ClientKissState.carryInfo; }
    private static int lastBase = -1;
    private static Field reqField;
    private static final ResourceLocation XP_ORB = ResourceLocation.withDefaultNamespace("hud/experience_bar_progress");



    public static void onRender(ScreenEvent.Render.Post event) {
        if (!(event.getScreen() instanceof WaystoneSelectionScreenBase screen)) return;
        if (info().riders().isEmpty() && info().selfExtra() == 0) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;

        WarpRequirement hovered = findHovered(screen.children());
        if (hovered != null) lastBase = WaystonesCarry.baseLevels(hovered);
        int base = lastBase;

        GuiGraphics g = event.getGuiGraphics();
        Font font = mc.font;
        int x = screen.getGuiLeft() + screen.getXSize() + 6;
        int y = screen.getGuiTop() + 4;
        int rows = info().riders().size() + 1;
        int w = 150, h = 26 + rows * 12;
        if (x + w > screen.width - 2) x = Math.max(2, screen.getGuiLeft() - w - 6);   // не влезает справа — слева

        g.pose().pushPose();
        g.pose().translate(0, 0, 300);
        g.fill(x, y, x + w, y + h, 0xD0100810);
        g.renderOutline(x, y, w, h, 0xFFB05A8C);
        g.drawString(font, Component.translatable("kissmod.waystones.title"), x + 5, y + 4, 0xFFFFB0D8, false);
        g.drawString(font, base < 0 ? Component.translatable("kissmod.waystones.hover")
                        : Component.translatable("kissmod.waystones.base", base), x + 5, y + 14, 0xFFA0A0A0, false);

        int yy = y + 26;
        // ты сам
        int needSelf = base < 0 ? -1 : base + info().selfExtra();
        row(g, font, x, yy, w, mc.player.getGameProfile().getName() + (info().selfExtra() > 0 ? " (+1 pet)" : ""),
                mc.player.experienceLevel, needSelf, mc.player.getAbilities().instabuild);
        yy += 12;
        for (KissCarryInfoPayload.Entry e : info().riders()) {
            int need = base < 0 ? -1 : base + e.extra();
            row(g, font, x, yy, w, e.name() + (e.extra() > 0 ? " (+1 pet)" : ""), e.level(), need, e.creative());
            yy += 12;
        }
        g.pose().popPose();
    }

    private static void row(GuiGraphics g, Font font, int x, int y, int w, String name, int have, int need, boolean creative) {
        g.drawString(font, font.plainSubstrByWidth(name, w - 62), x + 5, y, 0xFFFFFFFF, false);
        String txt;
        int color;
        if (creative) { txt = "free"; color = 0xFF80E080; }
        else if (need < 0) { txt = have + " lv"; color = 0xFFC0C0C0; }
        else { txt = need + " / " + have + " lv"; color = have >= need ? 0xFF55FF55 : 0xFFFF5555; }
        g.drawString(font, txt, x + w - 5 - font.width(txt), y, color, false);
    }

    /** Ищем кнопку камня под курсором и берём её цену (поле Waystones читаем, но не меняем). */
    private static WarpRequirement findHovered(List<? extends GuiEventListener> children) {
        for (GuiEventListener l : children) {
            if (l instanceof WaystoneButton b && b.isHovered()) {
                try {
                    if (reqField == null) { reqField = WaystoneButton.class.getDeclaredField("warpRequirement"); reqField.setAccessible(true); }
                    return (WarpRequirement) reqField.get(b);
                } catch (Throwable t) { return null; }
            }
            if (l instanceof ContainerEventHandler c) {
                WarpRequirement r = findHovered(c.children());
                if (r != null) return r;
            }
        }
        return null;
    }
}
