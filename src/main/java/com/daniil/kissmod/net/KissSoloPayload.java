package com.daniil.kissmod.net;

import com.daniil.kissmod.KissMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Сервер → клиенты: сцена «на себя» началась. (x, y, z) — где стоит, (fx, fz) — куда смотрит.
 * watch — этот клиент ближе 8 блоков и смотрит катсцену; elapsed — сколько тиков сцена уже идёт.
 */
public record KissSoloPayload(int entityId, int kind, int seed, double x, double y, double z, float fx, float fz,
                              boolean watch, int elapsed) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<KissSoloPayload> TYPE = new CustomPacketPayload.Type<>(KissMod.id("solo"));
    public static final StreamCodec<FriendlyByteBuf, KissSoloPayload> CODEC =
            StreamCodec.ofMember(KissSoloPayload::write, KissSoloPayload::new);

    public KissSoloPayload(FriendlyByteBuf buf) {
        this(buf.readVarInt(), buf.readByte(), buf.readInt(), buf.readDouble(), buf.readDouble(), buf.readDouble(),
                buf.readFloat(), buf.readFloat(), buf.readBoolean(), buf.readVarInt());
    }

    private void write(FriendlyByteBuf buf) {
        buf.writeVarInt(entityId); buf.writeByte(kind); buf.writeInt(seed);
        buf.writeDouble(x); buf.writeDouble(y); buf.writeDouble(z);
        buf.writeFloat(fx); buf.writeFloat(fz);
        buf.writeBoolean(watch); buf.writeVarInt(elapsed);
    }

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() { return TYPE; }
}
