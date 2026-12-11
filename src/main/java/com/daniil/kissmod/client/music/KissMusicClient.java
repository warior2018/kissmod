package com.daniil.kissmod.client.music;

import com.daniil.kissmod.KissMod;
import com.daniil.kissmod.music.KissMusic;
import com.daniil.kissmod.music.MusicPayloads;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Stream;

/**
 * Свои пластинки — клиент. Папка с музыкой: <игра>/kissmod_music; кэш скачанного: <игра>/kissmod_music_cache.
 * Загрузка на сервер — кусками (4 за тик), скачивание — по запросу, проигрывание — DiscSound с нужного места.
 */
public final class KissMusicClient {
    private KissMusicClient() {}

    private static final int UPLOAD_PER_TICK = 4;

    private record Pending(String id, String title, long startTick) {}
    private record Upload(String id, String title, byte[] data, int seconds, int[] next) {}
    private static final class Download { byte[] buf; boolean[] got; int received; String title = ""; }

    private static final Map<BlockPos, DiscSound> PLAYING = new HashMap<>();
    private static final Map<BlockPos, Pending> WAITING = new HashMap<>();
    private static final Map<String, Download> DOWNLOADS = new HashMap<>();
    private static final ArrayDeque<Upload> UPLOADS = new ArrayDeque<>();
    private static long ticks;

    public static Path musicDir() {
        Path d = FMLPaths.GAMEDIR.get().resolve("kissmod_music");
        try { Files.createDirectories(d); } catch (Exception ignored) { }
        return d;
    }

    private static Path cacheDir() {
        Path d = FMLPaths.GAMEDIR.get().resolve("kissmod_music_cache");
        try { Files.createDirectories(d); } catch (Exception ignored) { }
        return d;
    }

    private static Path cached(String id) {
        return cacheDir().resolve(id + ".mp3");
    }

    public static List<Path> listTracks() {
        try (Stream<Path> s = Files.list(musicDir())) {
            return s.filter(p -> p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".mp3")).sorted().toList();
        } catch (Exception e) {
            return List.of();
        }
    }

    public static void openBurnScreen() {
        Minecraft.getInstance().setScreen(new BurnScreen());
    }

    /** Выбрали трек: читаем, считаем sha1 и длину (в фоне), кладём в свой кэш и отправляем на сервер. */
    public static void burn(Path file) {
        String title = file.getFileName().toString().replaceFirst("(?i)\\.mp3$", "");
        Util.backgroundExecutor().execute(() -> {
            try {
                byte[] data = Files.readAllBytes(file);
                Minecraft mc = Minecraft.getInstance();
                if (data.length > MusicPayloads.MAX_SIZE) {
                    mc.execute(() -> { if (mc.player != null) mc.player.displayClientMessage(Component.translatable("kissmod.music.too_big"), true); });
                    return;
                }
                String id = KissMusic.sha1(data);
                int seconds = Mp3Stream.seconds(data);
                if (!Files.exists(cached(id))) Files.write(cached(id), data);
                mc.execute(() -> UPLOADS.add(new Upload(id, title, data, seconds, new int[]{0})));
            } catch (Exception e) {
                KissMod.LOGGER.error("kissmod: не удалось прочитать трек", e);
            }
        });
    }

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        ticks++;
        Minecraft mc = Minecraft.getInstance();
        if (mc.getConnection() == null || mc.player == null) return;
        Upload u = UPLOADS.peek();
        if (u != null) {
            int chunks = (u.data().length + MusicPayloads.CHUNK - 1) / MusicPayloads.CHUNK;
            for (int n = 0; n < UPLOAD_PER_TICK && u.next()[0] < chunks; n++) {
                int i = u.next()[0]++;
                int off = i * MusicPayloads.CHUNK;
                byte[] part = Arrays.copyOfRange(u.data(), off, Math.min(u.data().length, off + MusicPayloads.CHUNK));
                PacketDistributor.sendToServer(new MusicPayloads.Upload(u.id(), u.title(), u.data().length, u.seconds(), i, part));
            }
            if (ticks % 5 == 0 || u.next()[0] >= chunks) {
                mc.player.displayClientMessage(Component.translatable("kissmod.music.uploading", u.title(),
                        100 * u.next()[0] / Math.max(1, chunks)), true);
            }
            if (u.next()[0] >= chunks) UPLOADS.poll();
        }
    }

    /** Сервер: проигрыватель играет / остановился. */
    public static void onPlay(MusicPayloads.Play p) {
        Minecraft mc = Minecraft.getInstance();
        stopAt(p.pos());
        WAITING.remove(p.pos());
        if (!p.playing() || !KissMusic.validId(p.id())) return;
        Pending pend = new Pending(p.id(), p.title(), ticks - p.elapsed());
        if (Files.exists(cached(p.id()))) {
            start(p.pos(), pend);
        } else {
            WAITING.put(p.pos(), pend);
            if (!DOWNLOADS.containsKey(p.id())) {
                Download d = new Download();
                d.title = p.title();
                DOWNLOADS.put(p.id(), d);
                PacketDistributor.sendToServer(new MusicPayloads.Request(p.id()));
            }
        }
    }

    /** Сервер: кусок трека. Собрали весь — проверили, сохранили в кэш, запустили ждущие проигрыватели. */
    public static void onChunk(MusicPayloads.Chunk c) {
        Download d = DOWNLOADS.get(c.id());
        if (d == null || c.size() <= 0 || c.size() > MusicPayloads.MAX_SIZE) return;
        if (d.buf == null) {
            d.buf = new byte[c.size()];
            d.got = new boolean[(c.size() + MusicPayloads.CHUNK - 1) / MusicPayloads.CHUNK];
        }
        if (c.index() < 0 || c.index() >= d.got.length || d.got[c.index()]) return;
        int off = c.index() * MusicPayloads.CHUNK;
        System.arraycopy(c.data(), 0, d.buf, off, Math.min(c.data().length, d.buf.length - off));
        d.got[c.index()] = true;
        d.received++;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && (d.received % 10 == 0 || d.received == d.got.length)) {
            mc.player.displayClientMessage(Component.translatable("kissmod.music.loading", d.title, 100 * d.received / d.got.length), true);
        }
        if (d.received < d.got.length) return;
        DOWNLOADS.remove(c.id());
        try {
            if (!KissMusic.sha1(d.buf).equals(c.id())) return;
            Files.write(cached(c.id()), d.buf);
        } catch (Exception e) {
            KissMod.LOGGER.error("kissmod: не удалось сохранить трек", e);
            return;
        }
        for (Map.Entry<BlockPos, Pending> en : new ArrayList<>(WAITING.entrySet())) {
            if (en.getValue().id().equals(c.id())) {
                WAITING.remove(en.getKey());
                start(en.getKey(), en.getValue());
            }
        }
    }

    private static void start(BlockPos pos, Pending p) {
        Minecraft mc = Minecraft.getInstance();
        long skipMs = Math.max(0, (ticks - p.startTick()) * 50);
        DiscSound s = new DiscSound(cached(p.id()), pos, skipMs);
        PLAYING.put(pos, s);
        mc.getSoundManager().play(s);
        mc.gui.setNowPlaying(Component.literal(p.title()));
    }

    private static void stopAt(BlockPos pos) {
        DiscSound s = PLAYING.remove(pos);
        if (s != null) Minecraft.getInstance().getSoundManager().stop(s);
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        for (BlockPos pos : new ArrayList<>(PLAYING.keySet())) stopAt(pos);
        WAITING.clear();
        DOWNLOADS.clear();
        UPLOADS.clear();
    }
}
