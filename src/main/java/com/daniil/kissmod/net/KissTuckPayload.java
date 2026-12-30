package com.daniil.kissmod.net;

import com.daniil.kissmod.KissMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Сервер → игрок: тебя уложили в кровать (tucked=true) — кнопки «Встать» нет; false — снова можно вставать. */
public record KissTuckPayload(boolean tucked) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<KissTuckPayload> TYPE = new CustomPacketPayload.Type<>(KissMod.id("tuck"));
    public static final StreamCodec<FriendlyByteBuf, KissTuckPayload> CODEC =
            StreamCodec.ofMember(KissTuckPayload::write, KissTuckPayload::new);

    public KissTuckPayload(FriendlyByteBuf buf) { this(buf.readBoolean()); }

    private void write(FriendlyByteBuf buf) { buf.writeBoolean(tucked); }

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() { return TYPE; }
}
