package com.daniil.kissmod.net;

import com.daniil.kissmod.KissMod;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Сервер → клиенты: сущность лежит на кровати после поцелуя (днём, когда спать нельзя) / встала. */
public record KissLyingPayload(int entityId, BlockPos bed, boolean on) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<KissLyingPayload> TYPE = new CustomPacketPayload.Type<>(KissMod.id("lying"));
    public static final StreamCodec<FriendlyByteBuf, KissLyingPayload> CODEC =
            StreamCodec.ofMember(KissLyingPayload::write, KissLyingPayload::new);

    public KissLyingPayload(FriendlyByteBuf buf) { this(buf.readVarInt(), buf.readBlockPos(), buf.readBoolean()); }
    private void write(FriendlyByteBuf buf) { buf.writeVarInt(entityId); buf.writeBlockPos(bed); buf.writeBoolean(on); }

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() { return TYPE; }
}
