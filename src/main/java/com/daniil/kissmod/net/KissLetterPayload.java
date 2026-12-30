package com.daniil.kissmod.net;

import com.daniil.kissmod.KissMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Сервер → получатель: прилетает любовное письмо. phrase — номер фразы, remind — «напоминание», а не первое письмо. */
public record KissLetterPayload(String sender, int phrase, boolean remind) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<KissLetterPayload> TYPE = new CustomPacketPayload.Type<>(KissMod.id("letter"));
    public static final StreamCodec<FriendlyByteBuf, KissLetterPayload> CODEC =
            StreamCodec.ofMember(KissLetterPayload::write, KissLetterPayload::new);

    public KissLetterPayload(FriendlyByteBuf buf) { this(buf.readUtf(64), buf.readVarInt(), buf.readBoolean()); }

    private void write(FriendlyByteBuf buf) { buf.writeUtf(sender, 64); buf.writeVarInt(phrase); buf.writeBoolean(remind); }

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() { return TYPE; }
}
