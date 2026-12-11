package com.daniil.kissmod.net;

import com.daniil.kissmod.KissMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Клиент → сервер: «я включил/выключил конус (K)». */
public record KissTargetingPayload(boolean on) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<KissTargetingPayload> TYPE = new CustomPacketPayload.Type<>(KissMod.id("targeting"));
    public static final StreamCodec<FriendlyByteBuf, KissTargetingPayload> CODEC =
            StreamCodec.ofMember(KissTargetingPayload::write, KissTargetingPayload::new);

    public KissTargetingPayload(FriendlyByteBuf buf) { this(buf.readBoolean()); }
    private void write(FriendlyByteBuf buf) { buf.writeBoolean(on); }

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() { return TYPE; }
}
