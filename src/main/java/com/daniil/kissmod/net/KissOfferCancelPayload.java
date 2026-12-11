package com.daniil.kissmod.net;

import com.daniil.kissmod.KissMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Сервер → клиент: «приглашение больше не актуально» (кто-то другой уже принял). */
public record KissOfferCancelPayload(int senderId) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<KissOfferCancelPayload> TYPE = new CustomPacketPayload.Type<>(KissMod.id("offer_cancel"));
    public static final StreamCodec<FriendlyByteBuf, KissOfferCancelPayload> CODEC =
            StreamCodec.ofMember(KissOfferCancelPayload::write, KissOfferCancelPayload::new);

    public KissOfferCancelPayload(FriendlyByteBuf buf) { this(buf.readVarInt()); }
    private void write(FriendlyByteBuf buf) { buf.writeVarInt(senderId); }

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() { return TYPE; }
}
