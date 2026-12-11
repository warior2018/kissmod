package com.daniil.kissmod.net;

import com.daniil.kissmod.KissMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import java.util.UUID;

/** Клиент → сервер: «напомнить вот этому игроку, что я его люблю» (меню по Y+I). */
public record KissLovePayload(UUID target) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<KissLovePayload> TYPE = new CustomPacketPayload.Type<>(KissMod.id("love"));
    public static final StreamCodec<FriendlyByteBuf, KissLovePayload> CODEC =
            StreamCodec.ofMember(KissLovePayload::write, KissLovePayload::new);

    public KissLovePayload(FriendlyByteBuf buf) { this(buf.readUUID()); }
    private void write(FriendlyByteBuf buf) { buf.writeUUID(target); }

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() { return TYPE; }
}
