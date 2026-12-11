package com.daniil.kissmod.music;

import com.daniil.kissmod.KissMod;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Пакеты своих пластинок. Трек передаётся кусками по 30 КБ. */
public final class MusicPayloads {
    private MusicPayloads() {}

    public static final int CHUNK = 30000;
    public static final int MAX_SIZE = 25 * 1024 * 1024;

    /** Клиент → сервер: кусок загружаемого трека. */
    public record Upload(String id, String title, int size, int seconds, int index, byte[] data) implements CustomPacketPayload {
        public static final Type<Upload> TYPE = new Type<>(KissMod.id("music_upload"));
        public static final StreamCodec<FriendlyByteBuf, Upload> CODEC = StreamCodec.ofMember(Upload::write, Upload::new);
        public Upload(FriendlyByteBuf b) { this(b.readUtf(64), b.readUtf(128), b.readVarInt(), b.readVarInt(), b.readVarInt(), b.readByteArray(CHUNK + 16)); }
        private void write(FriendlyByteBuf b) { b.writeUtf(id, 64); b.writeUtf(title, 128); b.writeVarInt(size); b.writeVarInt(seconds); b.writeVarInt(index); b.writeByteArray(data); }
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** Клиент → сервер: «пришли мне трек». */
    public record Request(String id) implements CustomPacketPayload {
        public static final Type<Request> TYPE = new Type<>(KissMod.id("music_request"));
        public static final StreamCodec<FriendlyByteBuf, Request> CODEC = StreamCodec.ofMember(Request::write, Request::new);
        public Request(FriendlyByteBuf b) { this(b.readUtf(64)); }
        private void write(FriendlyByteBuf b) { b.writeUtf(id, 64); }
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** Сервер → клиент: кусок трека. */
    public record Chunk(String id, int size, int index, byte[] data) implements CustomPacketPayload {
        public static final Type<Chunk> TYPE = new Type<>(KissMod.id("music_chunk"));
        public static final StreamCodec<FriendlyByteBuf, Chunk> CODEC = StreamCodec.ofMember(Chunk::write, Chunk::new);
        public Chunk(FriendlyByteBuf b) { this(b.readUtf(64), b.readVarInt(), b.readVarInt(), b.readByteArray(CHUNK + 16)); }
        private void write(FriendlyByteBuf b) { b.writeUtf(id, 64); b.writeVarInt(size); b.writeVarInt(index); b.writeByteArray(data); }
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** Сервер → клиенты: проигрыватель в pos играет трек (elapsed — сколько тиков уже играет) / остановился. */
    public record Play(BlockPos pos, String id, String title, int elapsed, boolean playing) implements CustomPacketPayload {
        public static final Type<Play> TYPE = new Type<>(KissMod.id("music_play"));
        public static final StreamCodec<FriendlyByteBuf, Play> CODEC = StreamCodec.ofMember(Play::write, Play::new);
        public Play(FriendlyByteBuf b) { this(b.readBlockPos(), b.readUtf(64), b.readUtf(128), b.readVarInt(), b.readBoolean()); }
        private void write(FriendlyByteBuf b) { b.writeBlockPos(pos); b.writeUtf(id, 64); b.writeUtf(title, 128); b.writeVarInt(elapsed); b.writeBoolean(playing); }
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }
}
