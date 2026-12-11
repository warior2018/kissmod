package com.daniil.kissmod.net;

import com.daniil.kissmod.KissMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Сервер → клиенты: поцелуй закончился (или прервался). */
public record KissEndPayload(int initiatorId, int targetId, boolean aborted) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<KissEndPayload> TYPE = new CustomPacketPayload.Type<>(KissMod.id("end"));
    public static final StreamCodec<FriendlyByteBuf, KissEndPayload> CODEC =
            StreamCodec.ofMember(KissEndPayload::write, KissEndPayload::new);

    public KissEndPayload(FriendlyByteBuf buf) { this(buf.readVarInt(), buf.readVarInt(), buf.readBoolean()); }
    private void write(FriendlyByteBuf buf) { buf.writeVarInt(initiatorId); buf.writeVarInt(targetId); buf.writeBoolean(aborted); }

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() { return TYPE; }
}
