package com.daniil.kissmod.net;

import com.daniil.kissmod.KissMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Клиент → сервер: «глажу по голове вот этого» (выбрал в конусе по I и подтвердил ЛКМ). */
public record KissPatPayload(int targetId) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<KissPatPayload> TYPE = new CustomPacketPayload.Type<>(KissMod.id("pat"));
    public static final StreamCodec<FriendlyByteBuf, KissPatPayload> CODEC =
            StreamCodec.ofMember(KissPatPayload::write, KissPatPayload::new);

    public KissPatPayload(FriendlyByteBuf buf) { this(buf.readVarInt()); }
    private void write(FriendlyByteBuf buf) { buf.writeVarInt(targetId); }

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() { return TYPE; }
}
