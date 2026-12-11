package com.daniil.kissmod.net;

import com.daniil.kissmod.KissMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Клиент → сервер: «встаю с кровати» (Shift). */
public record KissGetUpPayload() implements CustomPacketPayload {
    public static final KissGetUpPayload INSTANCE = new KissGetUpPayload();
    public static final CustomPacketPayload.Type<KissGetUpPayload> TYPE = new CustomPacketPayload.Type<>(KissMod.id("get_up"));
    public static final StreamCodec<FriendlyByteBuf, KissGetUpPayload> CODEC = StreamCodec.unit(INSTANCE);

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() { return TYPE; }
}
