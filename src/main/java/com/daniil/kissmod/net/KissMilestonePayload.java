package com.daniil.kissmod.net;

import com.daniil.kissmod.KissMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Сервер → клиенты рядом: юбилейный поцелуй (10/50/100…) — число над парой. show/until — тики от старта сцены. */
public record KissMilestonePayload(int count, int tier, double x, double y, double z, int show, int until)
        implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<KissMilestonePayload> TYPE = new CustomPacketPayload.Type<>(KissMod.id("milestone"));
    public static final StreamCodec<FriendlyByteBuf, KissMilestonePayload> CODEC =
            StreamCodec.ofMember(KissMilestonePayload::write, KissMilestonePayload::new);

    public KissMilestonePayload(FriendlyByteBuf buf) {
        this(buf.readVarInt(), buf.readByte(), buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readVarInt(), buf.readVarInt());
    }

    private void write(FriendlyByteBuf buf) {
        buf.writeVarInt(count); buf.writeByte(tier);
        buf.writeDouble(x); buf.writeDouble(y); buf.writeDouble(z);
        buf.writeVarInt(show); buf.writeVarInt(until);
    }

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() { return TYPE; }
}
