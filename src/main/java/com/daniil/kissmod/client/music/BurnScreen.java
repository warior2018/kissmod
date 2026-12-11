package com.daniil.kissmod.client.music;

import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.nio.file.Path;
import java.util.List;

/** Окно «записать трек»: список .mp3 из папки kissmod_music. */
public class BurnScreen extends Screen {
    private static final int PER_PAGE = 8;
    private List<Path> files = List.of();
    private int page;

    public BurnScreen() {
        super(Component.translatable("kissmod.music.title"));
    }

    @Override
    protected void init() {
        files = KissMusicClient.listTracks();
        int pages = Math.max(1, (files.size() + PER_PAGE - 1) / PER_PAGE);
        page = Math.min(page, pages - 1);
        int w = 260, x = (width - w) / 2, y = 52;
        for (int i = page * PER_PAGE; i < Math.min(files.size(), (page + 1) * PER_PAGE); i++) {
            Path f = files.get(i);
            String name = f.getFileName().toString().replaceFirst("(?i)\\.mp3$", "");
            if (name.length() > 40) name = name.substring(0, 39) + "…";
            addRenderableWidget(Button.builder(Component.literal(name), b -> {
                KissMusicClient.burn(f);
                onClose();
            }).bounds(x, y, w, 20).build());
            y += 22;
        }
        int by = height - 32;
        addRenderableWidget(Button.builder(Component.literal("<"), b -> { page = Math.max(0, page - 1); rebuildWidgets(); })
                .bounds(x, by, 20, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("kissmod.music.open"),
                b -> Util.getPlatform().openFile(KissMusicClient.musicDir().toFile())).bounds(x + 24, by, 104, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("kissmod.music.refresh"), b -> rebuildWidgets())
                .bounds(x + 132, by, 104, 20).build());
        addRenderableWidget(Button.builder(Component.literal(">"), b -> { page = Math.min(pages - 1, page + 1); rebuildWidgets(); })
                .bounds(x + w - 20, by, 20, 20).build());
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float pt) {
        super.render(g, mouseX, mouseY, pt);
        g.drawCenteredString(font, title, width / 2, 16, 0xFFFFC0DD);
        g.drawCenteredString(font, Component.translatable("kissmod.music.hint"), width / 2, 30, 0xFFAAAAAA);
        if (files.isEmpty()) g.drawCenteredString(font, Component.translatable("kissmod.music.empty"), width / 2, 70, 0xFFFFFFFF);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
