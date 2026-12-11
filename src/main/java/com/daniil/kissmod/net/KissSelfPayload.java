package com.daniil.kissmod.net;

import com.daniil.kissmod.KissMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Клиент → сервер: «съесть/выпить самому» (режим I + колесо мыши). */
public record KissSelfPayload() implements CustomPacketPayload {
    public static final KissSelfPayload INSTANCE = new KissSelfPayload();
    public static final CustomPacketPayload.Type<KissSelfPayload> TYPE = new CustomPacketPayload.Type<>(KissMod.id("self"));
    public static final StreamCodec<FriendlyByteBuf, KissSelfPayload> CODEC = StreamCodec.unit(INSTANCE);

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() { return TYPE; }
}
