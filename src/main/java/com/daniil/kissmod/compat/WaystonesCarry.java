package com.daniil.kissmod.compat;

import com.daniil.kissmod.net.KissCarryInfoPayload;
import net.blay09.mods.balm.api.Balm;
import net.blay09.mods.waystones.api.event.WaystoneTeleportEvent;
import net.blay09.mods.waystones.api.requirement.WarpRequirement;
import net.blay09.mods.waystones.requirement.CombinedRequirement;
import net.blay09.mods.waystones.requirement.ExperienceLevelRequirement;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.*;

/**
 * Carry On + Waystones.
 *  - С ношей на руках (игрок или животное) ПКМ по камню телепорта открывает его меню, а не ставит ношу на землю.
 *  - Waystones сам переносит всех, кто «сидит» на игроке (так Carry On держит игроков), и рассаживает их обратно —
 *    в том числе цепочкой: ты держишь того, кто держит третьего.
 *  - Опыт: каждый перенесённый игрок платит столько же уровней, сколько ты; за животное на руках +1 уровень тому,
 *    кто его несёт. Если хоть кому-то не хватает — телепорт не происходит, и в чат пишется, кому.
 * Пользуемся только открытым API Waystones (событие телепорта и требования), их код не меняем.
 */
public final class WaystonesCarry {
    private WaystonesCarry() {}

    private static final Set<UUID> SYNCED = new HashSet<>();

    public static void init() {
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, WaystonesCarry::onBlockClick);
        NeoForge.EVENT_BUS.addListener(WaystonesCarry::onServerTick);
        Balm.getEvents().onEvent(WaystoneTeleportEvent.Pre.class, WaystonesCarry::onTeleportPre);
    }

    // ---------- открыть меню камня с ношей ----------
    private static void onBlockClick(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || event.getHand() != InteractionHand.MAIN_HAND) return;
        BlockState state = p.level().getBlockState(event.getPos());
        if (!"waystones".equals(BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace())) return;
        if (!CarryOnHook.carriesLiving(p)) return;
        state.useWithoutItem(p.level(), p, event.getHitVec());
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
    }

    // ---------- опыт за спутников ----------
    /** Все игроки, «сидящие» на carrier (и на них самих — цепочкой). */
    static List<ServerPlayer> riders(Entity carrier) {
        List<ServerPlayer> out = new ArrayList<>();
        Deque<Entity> q = new ArrayDeque<>(List.of(carrier));
        while (!q.isEmpty()) {
            for (Entity e : q.poll().getPassengers()) {
                if (e instanceof ServerPlayer sp && !out.contains(sp)) { out.add(sp); q.add(sp); }
            }
        }
        return out;
    }

    static int extra(Player p) { return CarryOnHook.carriesEntity(p) ? 1 : 0; }

    /** Сколько уровней Waystones берёт за этот телепорт (сумма всех «уровневых» требований). */
    public static int baseLevels(WarpRequirement r) {
        if (r instanceof ExperienceLevelRequirement x) return x.getLevels();
        if (r instanceof CombinedRequirement c) { int s = 0; for (WarpRequirement q : c.getRequirements()) s += baseLevels(q); return s; }
        return 0;
    }

    private static boolean free(Player p) { return p.getAbilities().instabuild; }

    private static void onTeleportPre(WaystoneTeleportEvent.Pre event) {
        if (!(event.getContext().getEntity() instanceof ServerPlayer carrier)) return;
        List<ServerPlayer> riders = riders(carrier);
        int selfExtra = extra(carrier);
        if (riders.isEmpty() && selfExtra == 0) return;
        WarpRequirement original = event.getRequirements();
        int base = baseLevels(original);

        // кому не хватает — сразу сообщаем и не телепортируем
        List<String> poor = new ArrayList<>();
        if (!free(carrier) && carrier.experienceLevel < base + selfExtra) poor.add(carrier.getGameProfile().getName() + " (" + (base + selfExtra) + ")");
        for (ServerPlayer r : riders)
            if (!free(r) && r.experienceLevel < base + extra(r)) poor.add(r.getGameProfile().getName() + " (" + (base + extra(r)) + ")");
        if (!poor.isEmpty()) {
            carrier.displayClientMessage(Component.translatable("kissmod.waystones.poor", String.join(", ", poor)).withStyle(ChatFormatting.RED), false);
            event.setCanceled(true);
            return;
        }
        List<WarpRequirement> all = new ArrayList<>();
        all.add(original);
        all.add(new CompanionCost(base, selfExtra, riders));
        event.setRequirements(new CombinedRequirement(all));
    }

    /** Доплата: carrier — только за своё животное; каждый спутник — базовую цену + своё животное. */
    private record CompanionCost(int base, int selfExtra, List<ServerPlayer> riders) implements WarpRequirement {
        private int cost(ServerPlayer r) { return free(r) ? 0 : base + extra(r); }

        @Override public boolean canAfford(Player carrier) {
            if (!free(carrier) && carrier.experienceLevel < base + selfExtra) return false;
            for (ServerPlayer r : riders) if (r.experienceLevel < cost(r)) return false;
            return true;
        }
        @Override public void consume(Player carrier) {
            if (!free(carrier) && selfExtra > 0) carrier.giveExperienceLevels(-selfExtra);
            for (ServerPlayer r : riders) if (cost(r) > 0) r.giveExperienceLevels(-cost(r));
        }
        @Override public void rollback(Player carrier) {
            if (!free(carrier) && selfExtra > 0) carrier.giveExperienceLevels(selfExtra);
            for (ServerPlayer r : riders) if (cost(r) > 0) r.giveExperienceLevels(cost(r));
        }
        @Override public void appendHoverText(Player carrier, List<Component> tooltip) {
            for (ServerPlayer r : riders)
                tooltip.add(Component.translatable("kissmod.waystones.rider", r.getGameProfile().getName(), cost(r)));
            if (selfExtra > 0) tooltip.add(Component.translatable("kissmod.waystones.animal", selfExtra));
        }
        @Override public boolean isEmpty() { return selfExtra == 0 && riders.isEmpty(); }
    }

    // ---------- данные для подменю в окне Waystones ----------
    private static void onServerTick(ServerTickEvent.Post event) {
        if (event.getServer().getTickCount() % 10 != 0) return;
        for (ServerPlayer p : event.getServer().getPlayerList().getPlayers()) {
            List<ServerPlayer> riders = riders(p);
            int self = extra(p);
            if (riders.isEmpty() && self == 0) {
                if (SYNCED.remove(p.getUUID())) PacketDistributor.sendToPlayer(p, new KissCarryInfoPayload(0, List.of()));
                continue;
            }
            List<KissCarryInfoPayload.Entry> list = new ArrayList<>();
            for (ServerPlayer r : riders)
                list.add(new KissCarryInfoPayload.Entry(r.getGameProfile().getName(), r.experienceLevel, extra(r), free(r)));
            PacketDistributor.sendToPlayer(p, new KissCarryInfoPayload(self, list));
            SYNCED.add(p.getUUID());
        }
    }
}
