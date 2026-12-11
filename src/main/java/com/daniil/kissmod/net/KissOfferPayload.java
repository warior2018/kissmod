package com.daniil.kissmod.net;

import com.daniil.kissmod.KissMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Сервер → клиент: «ты в чьём-то конусе — можно принять поцелуй» (показать подсказку у прицела). */
public record KissOfferPayload(int senderId, String senderName) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<KissOfferPayload> TYPE = new CustomPacketPayload.Type<>(KissMod.id("offer"));
    public static final StreamCodec<FriendlyByteBuf, KissOfferPayload> CODEC =
            StreamCodec.ofMember(KissOfferPayload::write, KissOfferPayload::new);

    public KissOfferPayload(FriendlyByteBuf buf) { this(buf.readVarInt(), buf.readUtf(64)); }
    private void write(FriendlyByteBuf buf) { buf.writeVarInt(senderId); buf.writeUtf(senderName, 64); }

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() { return TYPE; }
}
