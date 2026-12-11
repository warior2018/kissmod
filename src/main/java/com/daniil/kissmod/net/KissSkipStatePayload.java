package com.daniil.kissmod.net;

import com.daniil.kissmod.KissMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Сервер → двум участникам: кто держит Shift, сколько тиков уже держат оба (0..20) и пропущена ли сцена.
 */
public record KissSkipStatePayload(int initiatorId, int targetId, boolean initiatorHolds, boolean targetHolds,
                                   int progress, boolean skipped) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<KissSkipStatePayload> TYPE = new CustomPacketPayload.Type<>(KissMod.id("skip_state"));
    public static final StreamCodec<FriendlyByteBuf, KissSkipStatePayload> CODEC =
            StreamCodec.ofMember(KissSkipStatePayload::write, KissSkipStatePayload::new);

    public KissSkipStatePayload(FriendlyByteBuf buf) {
        this(buf.readVarInt(), buf.readVarInt(), buf.readBoolean(), buf.readBoolean(), buf.readVarInt(), buf.readBoolean());
    }

    private void write(FriendlyByteBuf buf) {
        buf.writeVarInt(initiatorId); buf.writeVarInt(targetId);
        buf.writeBoolean(initiatorHolds); buf.writeBoolean(targetHolds);
        buf.writeVarInt(progress); buf.writeBoolean(skipped);
    }

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() { return TYPE; }
}
