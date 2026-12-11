package com.daniil.kissmod.net;

import com.daniil.kissmod.KissMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Клиент → сервер: «держу / отпустил Shift» во время катсцены (пропуск). */
public record KissSkipPayload(boolean holding) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<KissSkipPayload> TYPE = new CustomPacketPayload.Type<>(KissMod.id("skip"));
    public static final StreamCodec<FriendlyByteBuf, KissSkipPayload> CODEC =
            StreamCodec.ofMember(KissSkipPayload::write, KissSkipPayload::new);

    public KissSkipPayload(FriendlyByteBuf buf) { this(buf.readBoolean()); }
    private void write(FriendlyByteBuf buf) { buf.writeBoolean(holding); }

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() { return TYPE; }
}
