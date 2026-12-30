package com.daniil.kissmod.net;

import com.daniil.kissmod.KissMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import java.util.ArrayList;
import java.util.List;

/**
 * Сервер → игрок, который несёт кого-то (Carry On): кто едет с ним через Waystones и сколько у них уровней.
 * selfExtra — доплата самого игрока (+1 уровень за животное на руках). Пустой список и 0 — никого не несёт.
 */
public record KissCarryInfoPayload(int selfExtra, List<Entry> riders) implements CustomPacketPayload {
    public record Entry(String name, int level, int extra, boolean creative) {}

    public static final CustomPacketPayload.Type<KissCarryInfoPayload> TYPE = new CustomPacketPayload.Type<>(KissMod.id("carry_info"));
    public static final StreamCodec<FriendlyByteBuf, KissCarryInfoPayload> CODEC =
            StreamCodec.ofMember(KissCarryInfoPayload::write, KissCarryInfoPayload::read);

    private static KissCarryInfoPayload read(FriendlyByteBuf buf) {
        int self = buf.readVarInt();
        int n = Math.min(buf.readVarInt(), 16);
        List<Entry> list = new ArrayList<>();
        for (int i = 0; i < n; i++) list.add(new Entry(buf.readUtf(64), buf.readVarInt(), buf.readVarInt(), buf.readBoolean()));
        return new KissCarryInfoPayload(self, list);
    }

    private void write(FriendlyByteBuf buf) {
        buf.writeVarInt(selfExtra);
        buf.writeVarInt(riders.size());
        for (Entry e : riders) { buf.writeUtf(e.name, 64); buf.writeVarInt(e.level); buf.writeVarInt(e.extra); buf.writeBoolean(e.creative); }
    }

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() { return TYPE; }
}
