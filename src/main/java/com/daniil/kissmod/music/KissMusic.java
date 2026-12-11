package com.daniil.kissmod.music;

import com.daniil.kissmod.KissMod;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.entity.JukeboxBlockEntity;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.*;

/**
 * Свои пластинки — сервер. Принимает загрузку трека (кусками), хранит файл в папке мира
 * (kissmod_music/<sha1>.mp3), раздаёт его тем, кто рядом с играющим проигрывателем, и останавливает
 * проигрыватель, когда трек закончился.
 */
public final class KissMusic {
    private KissMusic() {}

    private static final double HEAR_RADIUS = 64.0;
    private static final int CHUNKS_PER_TICK = 6; // на игрока

    private static final class Upload {
        String id, title;
        int size, seconds, received;
        byte[] buf;
        boolean[] got;
    }

    private static final class Playback {
        ResourceKey<Level> dim;
        BlockPos pos;
        String id, title;
        long start;
        int lengthTicks;
        final Set<UUID> told = new HashSet<>();
    }

    private record Send(String id, byte[] data, int[] next) {}

    private static final Map<UUID, Upload> UPLOADS = new HashMap<>();
    private static final Map<String, Playback> PLAYING = new HashMap<>();   // ключ: измерение + позиция
    private static final Map<UUID, ArrayDeque<Send>> SENDING = new HashMap<>();
    private static long now;

    public static boolean validId(String id) {
        return id != null && id.matches("[0-9a-f]{40}");
    }

    private static Path dir(MinecraftServer server) throws IOException {
        Path d = server.getWorldPath(LevelResource.ROOT).resolve("kissmod_music");
        Files.createDirectories(d);
        return d;
    }

    // ---------- загрузка ----------
    public static void onUpload(ServerPlayer p, MusicPayloads.Upload u) {
        if (p == null || !validId(u.id()) || u.size() <= 0 || u.size() > MusicPayloads.MAX_SIZE) return;
        Upload up = UPLOADS.get(p.getUUID());
        if (up == null || !up.id.equals(u.id())) {
            up = new Upload();
            up.id = u.id();
            up.title = u.title().isBlank() ? "Track" : u.title();
            up.size = u.size();
            up.seconds = Math.max(1, Math.min(3600, u.seconds()));
            up.buf = new byte[u.size()];
            up.got = new boolean[(u.size() + MusicPayloads.CHUNK - 1) / MusicPayloads.CHUNK];
            UPLOADS.put(p.getUUID(), up);
        }
        int i = u.index();
        if (i < 0 || i >= up.got.length || up.got[i]) return;
        int off = i * MusicPayloads.CHUNK;
        int len = Math.min(u.data().length, up.size - off);
        System.arraycopy(u.data(), 0, up.buf, off, len);
        up.got[i] = true;
        up.received++;
        if (up.received < up.got.length) return;

        UPLOADS.remove(p.getUUID());
        try {
            if (!sha1(up.buf).equals(up.id)) { p.displayClientMessage(Component.translatable("kissmod.music.bad"), true); return; }
            Files.write(dir(p.getServer()).resolve(up.id + ".mp3"), up.buf);
        } catch (Exception e) {
            KissMod.LOGGER.error("kissmod: не удалось сохранить трек", e);
            return;
        }
        burnDisc(p, up);
    }

    /** Пустую пластинку в руке — в свою с этим треком. */
    private static void burnDisc(ServerPlayer p, Upload up) {
        ItemStack disc = new ItemStack(KissMod.CUSTOM_DISC.get());
        CompoundTag tag = new CompoundTag();
        tag.putString(CustomDiscItem.TAG_ID, up.id);
        tag.putString(CustomDiscItem.TAG_TITLE, up.title);
        tag.putInt(CustomDiscItem.TAG_LEN, up.seconds);
        disc.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        for (InteractionHand hand : InteractionHand.values()) {
            ItemStack h = p.getItemInHand(hand);
            if (h.is(KissMod.BLANK_DISC.get())) {
                h.shrink(1);
                if (!p.getInventory().add(disc)) p.drop(disc, false);
                p.displayClientMessage(Component.translatable("kissmod.music.burned", up.title), true);
                return;
            }
        }
        p.displayClientMessage(Component.translatable("kissmod.music.no_blank"), true);
    }

    // ---------- раздача ----------
    public static void onRequest(ServerPlayer p, String id) {
        if (p == null || !validId(id)) return;
        try {
            Path f = dir(p.getServer()).resolve(id + ".mp3");
            if (!Files.exists(f)) return;
            SENDING.computeIfAbsent(p.getUUID(), k -> new ArrayDeque<>()).add(new Send(id, Files.readAllBytes(f), new int[]{0}));
        } catch (IOException e) {
            KissMod.LOGGER.error("kissmod: не удалось прочитать трек", e);
        }
    }

    // ---------- проигрыватель ----------
    private static String key(Level level, BlockPos pos) {
        return level.dimension().location() + "@" + pos.asLong();
    }

    /** Вызывается из миксина: проигрыватель начал играть. */
    public static void onJukeboxStart(LevelAccessor la, BlockPos pos) {
        if (!(la instanceof ServerLevel level) || !(level.getBlockEntity(pos) instanceof JukeboxBlockEntity jb)) return;
        ItemStack stack = jb.getTheItem();
        if (!stack.is(KissMod.CUSTOM_DISC.get())) return;
        CompoundTag tag = CustomDiscItem.data(stack);
        String id = tag.getString(CustomDiscItem.TAG_ID);
        if (!validId(id)) return;
        Playback pb = new Playback();
        pb.dim = level.dimension();
        pb.pos = pos.immutable();
        pb.id = id;
        pb.title = tag.getString(CustomDiscItem.TAG_TITLE);
        pb.start = now;
        pb.lengthTicks = Math.max(20, tag.getInt(CustomDiscItem.TAG_LEN) * 20 + 10);
        PLAYING.put(key(level, pos), pb);
        tell(level, pb);
    }

    /** Вызывается из миксина: проигрыватель остановился (вынули пластинку, сломали и т. п.). */
    public static void onJukeboxStop(LevelAccessor la, BlockPos pos) {
        if (!(la instanceof ServerLevel level)) return;
        Playback pb = PLAYING.remove(key(level, pos));
        if (pb == null) return;
        MusicPayloads.Play stop = new MusicPayloads.Play(pb.pos, pb.id, pb.title, 0, false);
        for (ServerPlayer p : level.players()) {
            if (pb.told.contains(p.getUUID()) || p.position().distanceTo(Vec3.atCenterOf(pos)) < HEAR_RADIUS + 16) {
                PacketDistributor.sendToPlayer(p, stop);
            }
        }
    }

    /** Сообщаем о треке тем, кто рядом и ещё не знает (подошедшие позже — с того же места). */
    private static void tell(ServerLevel level, Playback pb) {
        Vec3 c = Vec3.atCenterOf(pb.pos);
        for (ServerPlayer p : level.players()) {
            if (pb.told.contains(p.getUUID()) || p.position().distanceTo(c) > HEAR_RADIUS) continue;
            pb.told.add(p.getUUID());
            PacketDistributor.sendToPlayer(p, new MusicPayloads.Play(pb.pos, pb.id, pb.title, (int) (now - pb.start), true));
        }
    }

    @SubscribeEvent
    public static void onTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        now = server.getTickCount();
        // трек закончился — останавливаем проигрыватель; новых слушателей — оповещаем
        for (Playback pb : new ArrayList<>(PLAYING.values())) {
            ServerLevel level = server.getLevel(pb.dim);
            if (level == null) { PLAYING.values().remove(pb); continue; }
            if (now - pb.start >= pb.lengthTicks) {
                if (level.getBlockEntity(pb.pos) instanceof JukeboxBlockEntity jb) {
                    jb.getSongPlayer().stop(level, jb.getBlockState()); // вызовет onJukeboxStop
                } else {
                    onJukeboxStop(level, pb.pos);
                }
            } else if (now % 20 == 0) {
                tell(level, pb);
            }
        }
        // раздаём куски треков
        Iterator<Map.Entry<UUID, ArrayDeque<Send>>> it = SENDING.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, ArrayDeque<Send>> en = it.next();
            ServerPlayer p = server.getPlayerList().getPlayer(en.getKey());
            if (p == null) { it.remove(); continue; }
            ArrayDeque<Send> q = en.getValue();
            for (int n = 0; n < CHUNKS_PER_TICK && !q.isEmpty(); n++) {
                Send s = q.peek();
                int i = s.next()[0]++;
                int off = i * MusicPayloads.CHUNK;
                int len = Math.min(MusicPayloads.CHUNK, s.data().length - off);
                PacketDistributor.sendToPlayer(p, new MusicPayloads.Chunk(s.id(), s.data().length, i,
                        Arrays.copyOfRange(s.data(), off, off + len)));
                if (off + len >= s.data().length) q.poll();
            }
            if (q.isEmpty()) it.remove();
        }
    }

    @SubscribeEvent
    public static void onStopped(ServerStoppedEvent event) {
        UPLOADS.clear();
        PLAYING.clear();
        SENDING.clear();
    }

    public static String sha1(byte[] data) throws Exception {
        byte[] h = MessageDigest.getInstance("SHA-1").digest(data);
        StringBuilder sb = new StringBuilder();
        for (byte b : h) sb.append(String.format("%02x", b));
        return sb.toString();
    }
}
