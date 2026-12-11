package com.daniil.kissmod.net;

import com.daniil.kissmod.KissMod;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Сервер → клиенты: поцелуй начался.
 * (cx, cy, cz) — точка между партнёрами на уровне ног, (ux, uz) — направление от центра к отправителю.
 * variant — номер KissVariant; bed — изголовье кровати (только для варианта BED, иначе BlockPos.ZERO);
 * initiatorOnTop — на кровати: кто лежит сверху (выбирает сервер случайно, чтобы у всех совпадало).
 */
public record KissStartPayload(int initiatorId, int targetId, double cx, double cy, double cz, float ux, float uz,
                               int variant, BlockPos bed, boolean initiatorOnTop, int seed,
                               int coverWho, double coverX, double coverY, double coverZ,
                               float victimTurn, int elapsed) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<KissStartPayload> TYPE = new CustomPacketPayload.Type<>(KissMod.id("start"));
    public static final StreamCodec<FriendlyByteBuf, KissStartPayload> CODEC =
            StreamCodec.ofMember(KissStartPayload::write, KissStartPayload::new);

    public KissStartPayload(FriendlyByteBuf buf) {
        this(buf.readVarInt(), buf.readVarInt(), buf.readDouble(), buf.readDouble(), buf.readDouble(),
                buf.readFloat(), buf.readFloat(), buf.readByte(), buf.readBlockPos(), buf.readBoolean(), buf.readInt(),
                buf.readVarInt() - 1, buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readFloat(),
                buf.readVarInt());
    }

    private void write(FriendlyByteBuf buf) {
        buf.writeVarInt(initiatorId); buf.writeVarInt(targetId);
        buf.writeDouble(cx); buf.writeDouble(cy); buf.writeDouble(cz);
        buf.writeFloat(ux); buf.writeFloat(uz);
        buf.writeByte(variant);
        buf.writeBlockPos(bed);
        buf.writeBoolean(initiatorOnTop);
        buf.writeInt(seed);
        buf.writeVarInt(coverWho + 1);
        buf.writeDouble(coverX); buf.writeDouble(coverY); buf.writeDouble(coverZ);
        buf.writeFloat(victimTurn);
        buf.writeVarInt(elapsed);
    }

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() { return TYPE; }
}
