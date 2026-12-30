package com.daniil.kissmod.compat;

import com.daniil.kissmod.net.KissTuckPayload;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.CanContinueSleepingEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Совместимость с Carry On: несёшь игрока на руках и жмёшь ПКМ по кровати — он ложится спать и сам встать не может
 * (кнопки «Встать» нет, утро его не будит). Будят его:
 *  - другой игрок — ПКМ по нему пустой рукой (без Shift; Shift+ПКМ — это снова поднять через Carry On);
 *  - урон, сломанная кровать, выход из игры;
 *  - через 5 минут — на всякий случай, чтобы никто не застрял навсегда.
 */
public final class TuckIntoBed {
    private TuckIntoBed() {}

    private record Tuck(BlockPos bed, UUID by, long until) {}
    private static final Map<UUID, Tuck> TUCKED = new HashMap<>();
    private static final int MAX_TICKS = 20 * 60 * 5;

    public static void init() {
        if (!ModList.get().isLoaded("carryon")) return;
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, TuckIntoBed::onBedClick);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, TuckIntoBed::onWakeClick);
        NeoForge.EVENT_BUS.addListener(TuckIntoBed::onContinueSleeping);
        NeoForge.EVENT_BUS.addListener(TuckIntoBed::onDamage);
        NeoForge.EVENT_BUS.addListener(TuckIntoBed::onLogout);
        NeoForge.EVENT_BUS.addListener(TuckIntoBed::onServerTick);
    }

    public static boolean isTucked(Entity e) { return TUCKED.containsKey(e.getUUID()); }

    private static void onBedClick(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || event.getHand() != InteractionHand.MAIN_HAND) return;
        BlockState state = p.level().getBlockState(event.getPos());
        if (!(state.getBlock() instanceof BedBlock)) return;
        ServerPlayer carried = null;
        for (Entity e : p.getPassengers()) if (e instanceof ServerPlayer sp) { carried = sp; break; }
        if (carried == null || !CarryOnHook.carriesPlayer(p)) return;

        BlockPos head = state.getValue(BedBlock.PART) == BedPart.HEAD ? event.getPos()
                : event.getPos().relative(state.getValue(BedBlock.FACING));
        event.setCanceled(true);
        if (p.level().getBlockState(head).getBlock() instanceof BedBlock
                && p.level().getBlockState(head).getValue(BedBlock.OCCUPIED)) {
            p.displayClientMessage(Component.translatable("kissmod.tuck.occupied"), true);
            return;
        }

        carried.stopRiding();
        CarryOnHook.clear(p);
        carried.teleportTo(head.getX() + 0.5, head.getY() + 0.6, head.getZ() + 0.5);
        carried.startSleeping(head);
        carried.serverLevel().updateSleepingPlayerList();
        TUCKED.put(carried.getUUID(), new Tuck(head, p.getUUID(), p.level().getGameTime() + MAX_TICKS));
        PacketDistributor.sendToPlayer(carried, new KissTuckPayload(true));

        p.level().playSound(null, head, SoundEvents.WOOL_PLACE, SoundSource.PLAYERS, 0.8f, 0.9f);
        p.displayClientMessage(Component.translatable("kissmod.tuck.done", carried.getDisplayName()), true);
        carried.displayClientMessage(Component.translatable("kissmod.tuck.you", p.getDisplayName()), true);
    }

    /** Разбудить: ПКМ пустой рукой без Shift по уложенному игроку. */
    private static void onWakeClick(PlayerInteractEvent.EntityInteract event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || !(event.getTarget() instanceof ServerPlayer t)) return;
        if (!isTucked(t) || p.isShiftKeyDown() || !p.getMainHandItem().isEmpty()) return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        release(t, true);
        t.displayClientMessage(Component.translatable("kissmod.tuck.woken", p.getDisplayName()), true);
    }

    private static void onContinueSleeping(CanContinueSleepingEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer t)) return;
        Tuck tk = TUCKED.get(t.getUUID());
        if (tk != null && t.level().getBlockState(tk.bed).getBlock() instanceof BedBlock) event.setContinueSleeping(true);
    }

    private static void onDamage(LivingIncomingDamageEvent event) {
        if (event.getEntity() instanceof ServerPlayer t && isTucked(t)) release(t, false);   // ванильный урон и так будит
    }

    private static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer t && isTucked(t)) release(t, true);
    }

    private static void onServerTick(ServerTickEvent.Post event) {
        if (TUCKED.isEmpty()) return;
        TUCKED.entrySet().removeIf(en -> {
            ServerPlayer t = event.getServer().getPlayerList().getPlayer(en.getKey());
            if (t == null) return true;
            boolean bedGone = !(t.level().getBlockState(en.getValue().bed).getBlock() instanceof BedBlock);
            if (!t.isSleeping() || t.isPassenger() || bedGone || t.level().getGameTime() > en.getValue().until) {
                PacketDistributor.sendToPlayer(t, new KissTuckPayload(false));
                if (t.isSleeping()) t.stopSleepInBed(false, true);
                return true;
            }
            return false;
        });
    }

    private static void release(ServerPlayer t, boolean wake) {
        if (TUCKED.remove(t.getUUID()) == null) return;
        PacketDistributor.sendToPlayer(t, new KissTuckPayload(false));
        if (wake && t.isSleeping()) t.stopSleepInBed(false, true);
    }
}
