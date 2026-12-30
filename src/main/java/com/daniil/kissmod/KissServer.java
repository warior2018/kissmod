package com.daniil.kissmod;

import com.daniil.kissmod.net.KissEndPayload;
import com.daniil.kissmod.net.KissOfferCancelPayload;
import com.daniil.kissmod.net.KissOfferPayload;
import com.daniil.kissmod.net.KissStartPayload;
import com.daniil.kissmod.net.KissSkipStatePayload;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.Vec3Argument;
import com.mojang.datafixers.util.Either;
import com.daniil.kissmod.net.KissLyingPayload;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.Unit;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.*;

/**
 * Серверная часть.
 * Кто держит конус (игрок с K или KissBot — всегда), тот «излучает» приглашения всем в своём конусе.
 * Поцелуй начинается, только когда оба держат конус (K) и смотрят друг другу в лицо. KissBot держит конус всегда.
 */
public final class KissServer {
    private KissServer() {}

    private static final int SCAN_EVERY = 5;           // как часто пересчитываем конусы (тики)
    private static final int OFFER_LIVE_TICKS = 15;    // подсказка гаснет через 0.75 с после выхода из конуса

    private static final class Kiss {
        ServerLevel level;
        UUID a, b;          // a — «отправитель» (его сторону снимаем первой), b — второй
        int aId, bId;
        Vec3 posA, posB, mid;
        float yawA, yawB;
        int ticks;
        KissVariant variant;
        BlockPos bed;       // только для BED
        boolean holdA, holdB;   // кто держит Shift
        int skipTicks;          // сколько тиков держат оба
        boolean skipped;
        int lastSentState = -1; // чтобы не слать одно и то же каждый тик
        // действия по I: что передаём (копия на момент старта) и из какого слота
        ItemStack gift = ItemStack.EMPTY;
        int giftSlot;
        boolean giftDone;
        // снег, который поставил мод (только его и убираем в конце)
        final List<BlockPos> snow = new ArrayList<>();
        ItemStack thrown = ItemStack.EMPTY; // «Фу!»: что выкинут
        int seed;               // случайность сцены (план перестрелки), одинаковая у всех
        int coverWho = -1;      // перестрелка: кто бежит за укрытие (0 — первый, 1 — второй, −1 — никто)
        Vec3 cover = Vec3.ZERO; // куда бежит
        KissStartPayload startPayload; // чтобы прислать подошедшим посреди сцены
        boolean aOnTop;                // кровать: кто сверху (у «сверху» — кто сидит)

        /** Где сейчас стоит участник (с учётом забега за укрытие). */
        Vec3 posOf(int who, double t) {
            Vec3 base = who == 0 ? posA : posB;
            if (who != coverWho) return base;
            return base.lerp(cover, KissTimeline.runProgress(t));
        }
    }

    /** Лежит на кровати после поцелуя (днём). */
    private record Lying(ServerLevel level, BlockPos bed, Vec3 pos, float yaw) {}
    private static final Map<UUID, Lying> LYING = new HashMap<>();

    /** center — середина изголовья (у двуспальной — между двумя кроватями), dbl — двуспальная. */
    private record BedSpot(BlockPos head, Direction facing, Vec3 posA, Vec3 posB, Vec3 center, boolean dbl) {}
    private static Integer forcedBedScene;   // /kissvariant bedside | bedtop — для проверки

    private record Offer(int senderEntityId, long expires) {}

    /** кому -> (от кого -> приглашение) */
    private static final Map<UUID, Map<UUID, Offer>> OFFERS = new HashMap<>();
    /** игроки с включённым конусом -> тик, когда включили */
    private static final Map<UUID, Long> TARGETING = new HashMap<>();
    private static final Map<UUID, Long> COOLDOWN = new HashMap<>();
    private static final List<Kiss> ACTIVE = new ArrayList<>();

    /**
     * Для других модов (mimiCutie): игрок сейчас в сцене поцелуя (не «действие» вроде еды или снежков).
     * Вызывается через рефлексию, поэтому сигнатуру не менять.
     */
    public static boolean inKissScene(UUID player) {
        for (Kiss k : ACTIVE) {
            if ((player.equals(k.a) || player.equals(k.b)) && !k.variant.isAction()) return true;
        }
        return false;
    }
    /**
     * Для других модов (Vanilla Pets): центр сцены поцелуя, в которой сейчас игрок (не «действие»), или null.
     * Вызывается через рефлексию, поэтому сигнатуру не менять.
     */
    public static Vec3 sceneCenter(UUID player) {
        for (Kiss k : ACTIVE) {
            if ((player.equals(k.a) || player.equals(k.b)) && !k.variant.isAction()) return k.mid;
        }
        return null;
    }

    /**
     * Для других модов (Vanilla Pets): кровать, на которой игрок сейчас по сцене kissmod — поцелуй в кровати или
     * «лежит после поцелуя» днём; иначе null. Вызывается через рефлексию, сигнатуру не менять.
     */
    public static BlockPos sceneBed(UUID player) {
        for (Kiss k : ACTIVE) {
            if ((player.equals(k.a) || player.equals(k.b)) && k.bed != null) return k.bed;
        }
        Lying l = LYING.get(player);
        return l != null ? l.bed() : null;
    }

    private static final Set<UUID> BUSY = new HashSet<>();
    private static long now;
    /** /kissvariant — принудительный вариант для тестов (null — случайно). */
    private static KissVariant forced;
    private static String bedFail = "";
    private static final Map<UUID, Long> PAT_COOLDOWN = new HashMap<>();
    private static final Map<UUID, Long> LOVE_COOLDOWN = new HashMap<>();
    /** Кому игрок уже отправлял «люблю» за эту сессию сервера — второе и дальше считаются напоминанием. */
    private static final Map<UUID, Set<UUID>> LOVE_SENT = new HashMap<>();
    public static final int LOVE_PHRASES = 3;
    private static final int LOVE_COOLDOWN_TICKS = 30 * 20;

    /** Сцена «на себя»: съесть / выпить самому. */
    private static final class Solo {
        ServerLevel level;
        UUID id;
        int entityId;
        KissVariant kind;
        int seed;
        KissTimeline.SelfPlan plan;
        Vec3 pos;
        float yaw;
        int ticks;
        ItemStack item = ItemStack.EMPTY; // копия на момент старта (для частиц)
        int slot;
        boolean consumed, skipHold, skipped;
        int skipTicks, lastSent = -1;
    }
    private static final List<Solo> SOLOS = new ArrayList<>();
    private static final Map<UUID, Long> LAST_HURT = new HashMap<>();
    private static final Map<UUID, Long> LAST_MSG = new HashMap<>();

    // ---------- пакеты от клиента ----------
    public static void onTargeting(ServerPlayer p, boolean on) {
        if (p == null) return;
        if (on && !p.isSpectator() && !BUSY.contains(p.getUUID())) {
            TARGETING.putIfAbsent(p.getUUID(), now);
        } else {
            TARGETING.remove(p.getUUID());
            withdrawOffersFrom(p.getServer(), p.getUUID());
        }
    }

    /** Shift во время катсцены: если держат оба (бот всегда «за») 1 секунду — переходим к концу сцены. */
    public static void onSkip(ServerPlayer p, boolean holding) {
        if (p == null) return;
        for (Solo s : SOLOS) if (s.id.equals(p.getUUID())) s.skipHold = holding;
        for (Kiss k : ACTIVE) {
            if (k.a.equals(p.getUUID())) k.holdA = holding;
            else if (k.b.equals(p.getUUID())) k.holdB = holding;
        }
    }

    private static void tickSkip(Kiss k, LivingEntity a, LivingEntity b) {
        KissTimeline.Timing tm = KissTimeline.timing(k.variant, k.seed);
        if (k.skipped || k.ticks >= tm.fadeOutStart()) return;
        boolean wantA = k.holdA || !(a instanceof ServerPlayer);
        boolean wantB = k.holdB || !(b instanceof ServerPlayer);
        // поглаживание без согласия — пропустить может любой из двоих (живой игрок) в одиночку
        boolean go = k.variant.isAction()
                ? (k.holdA && a instanceof ServerPlayer) || (k.holdB && b instanceof ServerPlayer)
                : wantA && wantB;
        k.skipTicks = go ? k.skipTicks + 1 : 0;
        if (k.skipTicks >= KissTimeline.SKIP_HOLD_TICKS) {
            k.skipped = true;
            k.ticks = tm.fadeOutStart(); // дальше — обычный уход в чёрное и конец
        }
        int state = (k.holdA ? 1 : 0) | (k.holdB ? 2 : 0) | (k.skipTicks << 2) | (k.skipped ? 1 << 10 : 0);
        if (state != k.lastSentState) {
            k.lastSentState = state;
            KissSkipStatePayload payload = new KissSkipStatePayload(k.aId, k.bId, k.holdA, k.holdB, k.skipTicks, k.skipped);
            if (k.skipped) {
                // пропустили — пусть и зрители перемотают анимацию, а не оборвут её резко
                PacketDistributor.sendToPlayersTrackingEntityAndSelf(a, payload);
                PacketDistributor.sendToPlayersTrackingEntityAndSelf(b, payload);
            } else {
                if (a instanceof ServerPlayer pa) PacketDistributor.sendToPlayer(pa, payload);
                if (b instanceof ServerPlayer pb) PacketDistributor.sendToPlayer(pb, payload);
            }
        }
    }

    // ---------- поглаживание по голове ----------
    public static void onPat(ServerPlayer p, int targetId) {
        if (p == null || p.isSpectator()) return;
        Long cd = PAT_COOLDOWN.get(p.getUUID());
        if (cd != null && cd > now && !p.isCreative()) {
            p.displayClientMessage(Component.translatable("kissmod.msg.pat_cooldown", (cd - now + 19) / 20), true);
            return;
        }
        if (!(p.serverLevel().getEntity(targetId) instanceof LivingEntity t)) return;
        if (!canKiss(p) || !canKiss(t)) {
            p.displayClientMessage(Component.translatable("kissmod.msg.busy"), true);
            return;
        }
        // сервер перепроверяет, что цель правда в конусе (чуть щедрее клиента)
        if (!KissCone.inCone(p, t, KissTimeline.CONE_RANGE + 0.5, KissTimeline.CONE_HALF_ANGLE + 3) || !p.hasLineOfSight(t)) return;
        KissVariant action = KissVariant.actionFor(p.getMainHandItem()); // пустая рука / цветок / снежок / еда / предмет
        if (action == KissVariant.FLOWER && p.getRandom().nextBoolean()) action = KissVariant.FLOWER_KISS; // 2 варианта цветов
        if (action == KissVariant.FOOD_JOY && KissVariant.isBadFood(p.getMainHandItem())) {
            action = KissVariant.FOOD_BAD;    // вредная еда — всегда «Фу!»
        } else if (action == KissVariant.FOOD_JOY) { // 3 сцены с едой — поровну
            KissVariant[] food = {KissVariant.FOOD_JOY, KissVariant.FOOD_FEED, KissVariant.FOOD_HAND};
            action = food[p.getRandom().nextInt(food.length)];
        }
        int before = ACTIVE.size();
        start(p, t, action);
        if (ACTIVE.size() > before) {
            PAT_COOLDOWN.put(p.getUUID(), now + KissTimeline.PAT_COOLDOWN_TICKS);
            Kiss k = ACTIVE.get(ACTIVE.size() - 1);
            if (action != KissVariant.PAT) {
                k.gift = p.getMainHandItem().copy();
                k.giftSlot = p.getInventory().selected;
            }
        }
    }

    // ---------- «я тебя люблю» (меню Y+I) ----------
    public static void onLove(ServerPlayer p, UUID targetId) {
        if (p == null) return;
        Long cd = LOVE_COOLDOWN.get(p.getUUID());
        if (cd != null && cd > now) {
            p.displayClientMessage(Component.translatable("kissmod.love.wait", (cd - now + 19) / 20), true);
            return;
        }
        ServerPlayer t = p.server.getPlayerList().getPlayer(targetId);
        if (t == null || t == p) return;
        LOVE_COOLDOWN.put(p.getUUID(), now + LOVE_COOLDOWN_TICKS);
        boolean remind = !LOVE_SENT.computeIfAbsent(p.getUUID(), k -> new HashSet<>()).add(targetId);
        int phrase = t.getRandom().nextInt(LOVE_PHRASES);
        // всем в чат — одна из нескольких фраз
        p.server.getPlayerList().broadcastSystemMessage(
                Component.translatable("kissmod.love.broadcast." + t.getRandom().nextInt(LOVE_PHRASES),
                                p.getDisplayName(), t.getDisplayName())
                        .withStyle(net.minecraft.ChatFormatting.LIGHT_PURPLE), false);
        // получателю — прилетающее письмо (рисует клиент), звук и сердечки над головой
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(t,
                new com.daniil.kissmod.net.KissLetterPayload(p.getGameProfile().getName(), phrase, remind));
        t.playNotifySound(SoundEvents.NOTE_BLOCK_CHIME.value(), SoundSource.PLAYERS, 1.0f, 1.4f);
        t.serverLevel().sendParticles(ParticleTypes.HEART, t.getX(), t.getY() + 2.1, t.getZ(), 7, 0.4, 0.2, 0.4, 0);
        p.displayClientMessage(Component.translatable("kissmod.love.sent", t.getDisplayName()), true);
    }

    // ---------- «на себя» ----------
    public static void onSelf(ServerPlayer p) {
        if (p == null || p.isSpectator()) return;
        KissVariant kind = KissVariant.selfFor(p.getMainHandItem());
        if (kind == null) return;
        Long cd = PAT_COOLDOWN.get(p.getUUID());
        if (cd != null && cd > now && !p.isCreative()) {
            p.displayClientMessage(Component.translatable("kissmod.msg.pat_cooldown", (cd - now + 19) / 20), true);
            return;
        }
        if (!canKiss(p)) { p.displayClientMessage(Component.translatable("kissmod.msg.busy"), true); return; }
        String why = unsafeReason(p);
        if (why != null) { tell(p, why); return; }

        Solo s = new Solo();
        s.level = p.serverLevel();
        s.id = p.getUUID();
        s.entityId = p.getId();
        s.kind = kind;
        s.seed = s.level.getRandom().nextInt();
        s.plan = KissTimeline.selfPlan(s.seed);
        s.pos = p.position();
        s.yaw = p.getYRot();
        s.item = p.getMainHandItem().copy();
        s.slot = p.getInventory().selected;
        SOLOS.add(s);
        BUSY.add(s.id);
        TARGETING.remove(s.id);
        withdrawOffersFrom(p.getServer(), s.id);
        PAT_COOLDOWN.put(s.id, now + KissTimeline.PAT_COOLDOWN_TICKS);
        sendSolo(s, p, 0);
    }

    /** Ближе 8 блоков — смотрят катсцену; дальше (до 64) — просто видят анимацию. */
    private static void sendSolo(Solo s, ServerPlayer actor, int elapsed) {
        Vec3 look = actor.getLookAngle();
        Vec3 f = new Vec3(look.x, 0, look.z);
        f = f.lengthSqr() < 1e-6 ? new Vec3(0, 0, 1) : f.normalize();
        for (ServerPlayer viewer : s.level.players()) {
            double d = viewer.position().distanceTo(s.pos);
            if (d > 64) continue;
            boolean watch = viewer == actor || (d <= KissTimeline.SELF_WATCH_RADIUS && !BUSY.contains(viewer.getUUID()));
            PacketDistributor.sendToPlayer(viewer, new com.daniil.kissmod.net.KissSoloPayload(s.entityId, s.kind.ordinal(),
                    s.seed, s.pos.x, s.pos.y, s.pos.z, (float) f.x, (float) f.z, watch, elapsed));
        }
    }

    private static void tickSolos(MinecraftServer server) {
        Iterator<Solo> it = SOLOS.iterator();
        while (it.hasNext()) {
            Solo s = it.next();
            s.ticks++;
            ServerPlayer p = server.getPlayerList().getPlayer(s.id);
            KissTimeline.Timing tm = s.plan.tm();
            boolean broken = p == null || !p.isAlive() || p.isSpectator() || p.level() != s.level;
            if (broken || s.ticks >= tm.total()) {
                it.remove();
                BUSY.remove(s.id);
                COOLDOWN.put(s.id, now + KissTimeline.AFTER_ACTION_BREATHER);
                KissEndPayload end = new KissEndPayload(s.entityId, s.entityId, broken);
                for (ServerPlayer viewer : s.level.players()) {
                    if (viewer.position().distanceTo(s.pos) <= 72) PacketDistributor.sendToPlayer(viewer, end);
                }
                continue;
            }
            hold(p, s.pos, s.yaw);
            // пропуск: актёр держит Shift 1 с — перематываем к концу (и у всех зрителей)
            if (!s.skipped && s.ticks < tm.fadeOutStart()) {
                s.skipTicks = s.skipHold ? s.skipTicks + 1 : 0;
                if (s.skipTicks >= KissTimeline.SKIP_HOLD_TICKS) {
                    s.skipped = true;
                    if (!s.consumed) consumeSolo(s, p);
                    s.ticks = tm.fadeOutStart();
                }
                int state = (s.skipHold ? 1 : 0) | (s.skipTicks << 2) | (s.skipped ? 1 << 10 : 0);
                if (state != s.lastSent) {
                    s.lastSent = state;
                    KissSkipStatePayload sp = new KissSkipStatePayload(s.entityId, s.entityId, s.skipHold, s.skipHold, s.skipTicks, s.skipped);
                    if (s.skipped) {
                        for (ServerPlayer viewer : s.level.players()) {
                            if (viewer.position().distanceTo(s.pos) <= 72) PacketDistributor.sendToPlayer(viewer, sp);
                        }
                    } else {
                        PacketDistributor.sendToPlayer(p, sp);
                    }
                }
            }
            soloEffects(s, p);
        }
    }

    /** Съедаем/выпиваем по-настоящему — со всеми эффектами предмета (бутылка вернётся сама). */
    private static void consumeSolo(Solo s, ServerPlayer p) {
        s.consumed = true;
        Inventory inv = p.getInventory();
        ItemStack inSlot = inv.getItem(s.slot);
        if (inSlot.isEmpty() || !ItemStack.isSameItemSameComponents(inSlot, s.item)) return; // переложили — без дюпа
        ItemStack rest = inSlot.finishUsingItem(s.level, p);
        if (inv.getItem(s.slot) == inSlot || inv.getItem(s.slot).isEmpty()) inv.setItem(s.slot, rest);
        inv.setChanged();
    }

    private static void soloEffects(Solo s, ServerPlayer p) {
        int t = s.ticks;
        ServerLevel level = s.level;
        Vec3 look = Vec3.directionFromRotation(0, s.yaw);
        Vec3 mouth = s.pos.add(look.scale(0.3)).add(0, 1.5, 0);
        KissTimeline.SelfPlan plan = s.plan;
        boolean drink = s.kind == KissVariant.SELF_DRINK;
        for (int b : plan.bites()) {
            if (t == b) {
                level.playSound(null, mouth.x, mouth.y, mouth.z, drink ? SoundEvents.GENERIC_DRINK : SoundEvents.GENERIC_EAT,
                        SoundSource.PLAYERS, 0.7F, 1.0F + 0.1F * level.getRandom().nextFloat());
                if (!drink && !s.item.isEmpty()) {
                    level.sendParticles(new net.minecraft.core.particles.ItemParticleOption(ParticleTypes.ITEM, s.item),
                            mouth.x, mouth.y, mouth.z, 6, 0.08, 0.08, 0.08, 0.05);
                }
            }
        }
        if (t == plan.consume() && !s.consumed) consumeSolo(s, p);
        if (t == plan.burp()) {
            level.playSound(null, mouth.x, mouth.y, mouth.z, SoundEvents.PLAYER_BURP, SoundSource.PLAYERS, 1.0F, 0.9F);
            // облачко пузырьков изо рта: летят вперёд и чуть вверх, потом всплывают и лопаются
            var rnd = level.getRandom();
            for (int i = 0; i < 14; i++) {
                double vx = look.x * 0.09 + (rnd.nextDouble() - 0.5) * 0.06;
                double vy = 0.02 + rnd.nextDouble() * 0.04;
                double vz = look.z * 0.09 + (rnd.nextDouble() - 0.5) * 0.06;
                level.sendParticles(KissMod.BURP_BUBBLE.get(), mouth.x + (rnd.nextDouble() - 0.5) * 0.1,
                        mouth.y + (rnd.nextDouble() - 0.5) * 0.1, mouth.z + (rnd.nextDouble() - 0.5) * 0.1,
                        0, vx, vy, vz, 1.0);
            }
        }
    }

    /** null — можно; иначе ключ перевода с причиной. */
    private static String unsafeReason(LivingEntity e) {
        if (!(e instanceof ServerPlayer p)) return null; // бот неуязвим и монстров не боится
        Long hurt = LAST_HURT.get(p.getUUID());
        if (hurt != null && now - hurt < KissTimeline.RECENT_HURT_TICKS) return "kissmod.msg.hurt";
        Vec3 c = p.position();
        double r = KissTimeline.MONSTER_RADIUS, h = KissTimeline.MONSTER_HEIGHT;
        AABB box = new AABB(c.x - r, c.y - h, c.z - r, c.x + r, c.y + h, c.z + r);
        if (!p.level().getEntitiesOfClass(Monster.class, box, m -> m.isPreventingPlayerRest(p)).isEmpty()) {
            return "kissmod.msg.monsters";
        }
        return null;
    }

    private static void tellWait(ServerPlayer p, String key, long ticksLeft) {
        Long last = LAST_MSG.get(p.getUUID());
        if (last != null && now - last < 20) return;
        LAST_MSG.put(p.getUUID(), now);
        p.displayClientMessage(Component.translatable(key, (ticksLeft + 19) / 20), true);
    }

    private static void tell(LivingEntity e, String key) {
        if (!(e instanceof ServerPlayer p)) return;
        Long last = LAST_MSG.get(p.getUUID());
        if (last != null && now - last < 20) return; // не чаще раза в секунду
        LAST_MSG.put(p.getUUID(), now);
        p.displayClientMessage(Component.translatable(key), true);
    }

    /** Во время поцелуя оба неуязвимы. */
    @SubscribeEvent
    public static void onIncomingDamage(LivingIncomingDamageEvent event) {
        if (BUSY.contains(event.getEntity().getUUID())) event.setCanceled(true);
    }

    /** Запоминаем, когда игрок последний раз получил урон. */
    @SubscribeEvent
    public static void onDamaged(LivingDamageEvent.Post event) {
        if (event.getEntity() instanceof ServerPlayer && event.getNewDamage() > 0.0F) {
            LAST_HURT.put(event.getEntity().getUUID(), now);
        }
    }

    private static boolean canKiss(LivingEntity e) {
        if (!KissCone.isKissable(e) || BUSY.contains(e.getUUID()) || LYING.containsKey(e.getUUID())
                || e.isPassenger() || e.isSleeping()) return false;
        if (e instanceof Player pl && pl.isCreative()) return true; // в креативе перезарядки нет
        Long cd = COOLDOWN.get(e.getUUID());
        return cd == null || cd <= now;
    }

    // ---------- каждый тик ----------
    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        now = server.getTickCount();
        COOLDOWN.values().removeIf(t -> t < now);
        expireOffers(server);
        tickKisses(server);
        tickLying(server);
        tickSolos(server);
        Celebrations.tick();
        if (now % SCAN_EVERY == 0) scanCones(server);
    }

    private static void scanCones(MinecraftServer server) {
        double range = KissTimeline.CONE_RANGE + 0.5, angle = KissTimeline.CONE_HALF_ANGLE + 3; // чуть щедрее клиента (пинг)
        for (ServerLevel level : server.getAllLevels()) {
            List<LivingEntity> emitters = new ArrayList<>();
            for (ServerPlayer p : level.players()) {
                if (TARGETING.containsKey(p.getUUID())) emitters.add(p);
            }
            emitters.addAll(level.getEntities(KissMod.KISSBOT.get(), b -> true)); // бот держит конус всегда

            for (LivingEntity em : emitters) {
                if (!canKiss(em)) {
                    // держит конус, но поцелуй ещё на перезарядке — скажем, сколько ждать
                    Long cd = COOLDOWN.get(em.getUUID());
                    if (em instanceof ServerPlayer sp && cd != null && cd > now) tellWait(sp, "kissmod.msg.kiss_cooldown", cd - now);
                    continue;
                }
                for (LivingEntity t : KissCone.findInCone(em, level, range, angle)) {
                    if (!canKiss(em)) break; // мог уже начать поцелуй в этом же цикле
                    if (!canKiss(t)) continue;

                    if (t instanceof KissBot) {
                        // бот принимает сам — но только от игрока
                        if (em instanceof ServerPlayer) start(em, t, null);
                        continue;
                    }
                    if (!(t instanceof ServerPlayer tp)) continue;

                    // оба держат конус и смотрят друг на друга — принимают друг друга сами
                    boolean mutual = TARGETING.containsKey(tp.getUUID())
                            && KissCone.inCone(tp, em, range, angle) && tp.hasLineOfSight(em);
                    if (mutual) {
                        boolean emFirst = !(em instanceof ServerPlayer)
                                || TARGETING.getOrDefault(em.getUUID(), now) <= TARGETING.getOrDefault(tp.getUUID(), now);
                        if (emFirst) start(em, tp, null); else start(tp, em, null);
                        continue;
                    }
                    offer(em, tp);
                }
            }
        }
    }

    private static void offer(LivingEntity sender, ServerPlayer target) {
        Map<UUID, Offer> m = OFFERS.computeIfAbsent(target.getUUID(), k -> new HashMap<>());
        Offer old = m.put(sender.getUUID(), new Offer(sender.getId(), now + OFFER_LIVE_TICKS));
        if (old == null) {
            PacketDistributor.sendToPlayer(target, new KissOfferPayload(sender.getId(), sender.getName().getString()));
        }
    }

    private static void expireOffers(MinecraftServer server) {
        Iterator<Map.Entry<UUID, Map<UUID, Offer>>> it = OFFERS.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, Map<UUID, Offer>> entry = it.next();
            ServerPlayer target = server.getPlayerList().getPlayer(entry.getKey());
            Iterator<Offer> offers = entry.getValue().values().iterator();
            while (offers.hasNext()) {
                Offer o = offers.next();
                if (o.expires() < now) {
                    offers.remove();
                    if (target != null) PacketDistributor.sendToPlayer(target, new KissOfferCancelPayload(o.senderEntityId()));
                }
            }
            if (entry.getValue().isEmpty()) it.remove();
        }
    }

    private static void withdrawOffersFrom(MinecraftServer server, UUID sender) {
        if (server == null) return;
        for (Map.Entry<UUID, Map<UUID, Offer>> entry : OFFERS.entrySet()) {
            Offer o = entry.getValue().remove(sender);
            if (o == null) continue;
            ServerPlayer target = server.getPlayerList().getPlayer(entry.getKey());
            if (target != null) PacketDistributor.sendToPlayer(target, new KissOfferCancelPayload(o.senderEntityId()));
        }
        OFFERS.values().removeIf(Map::isEmpty);
    }

    // ---------- старт ----------
    /** override — конкретный вариант (поглаживание); null — случайный поцелуй. */
    private static void start(LivingEntity a, LivingEntity b, KissVariant override) {
        if (!(a.level() instanceof ServerLevel level) || a.level() != b.level()) return;
        // как у кровати: нельзя сразу после урона и рядом с враждебными мобами
        String why = unsafeReason(a);
        if (why == null) why = unsafeReason(b);
        if (why != null) {
            tell(a, why);
            tell(b, why);
            return;
        }
        MinecraftServer server = level.getServer();
        // поцелуй: ведущая роль (обнимает, наклоняет) — 70% у того, кто предложил, 30% у второго
        if (override == null && a instanceof ServerPlayer && b instanceof ServerPlayer && level.getRandom().nextFloat() < 0.30F) {
            LivingEntity swap = a;
            a = b;
            b = swap;
        }
        TARGETING.remove(a.getUUID());
        TARGETING.remove(b.getUUID());
        withdrawOffersFrom(server, a.getUUID());
        withdrawOffersFrom(server, b.getUUID());
        OFFERS.remove(a.getUUID());
        OFFERS.remove(b.getUUID());

        // выбираем вариант: поровну среди доступных
        List<KissVariant> options = new ArrayList<>(List.of(KissVariant.ORBIT, KissVariant.DIP));
        BedSpot bed = override == null ? findBed(level, a, b) : null;
        if (bed != null) {
            // у кровати шанс вдвое выше любого другого варианта: при 1, 2 и кровати — 25% / 25% / 50%
            options.add(KissVariant.BED);
            options.add(KissVariant.BED);
        }
        if (override == null && bed == null && forced == null && !bedFail.equals("kissmod.bed.none")) {
            // кровать рядом есть, но не подошла — скажем почему, чтобы было понятно, что поправить
            Component bedWhy = Component.translatable("kissmod.msg.no_bed", Component.translatable(bedFail));
            if (a instanceof ServerPlayer p) p.displayClientMessage(bedWhy, true);
            if (b instanceof ServerPlayer p) p.displayClientMessage(bedWhy, true);
        }
        KissVariant variant = override != null ? override : options.get(level.getRandom().nextInt(options.size()));
        if (override == null && forced != null) {
            if (options.contains(forced)) {
                variant = forced;
            } else {
                Component bedWhy = Component.translatable("kissmod.msg.no_bed", Component.translatable(bedFail));
                if (a instanceof ServerPlayer p) p.displayClientMessage(bedWhy, false);
                if (b instanceof ServerPlayer p) p.displayClientMessage(bedWhy, false);
            }
        }

        Vec3 pa = a.position(), pb = b.position();
        Vec3 dir = new Vec3(pb.x - pa.x, 0, pb.z - pa.z);
        if (dir.lengthSqr() < 1.0E-4) {
            Vec3 l = a.getLookAngle();
            dir = new Vec3(l.x, 0, l.z);
        }
        if (dir.lengthSqr() < 1.0E-4) dir = new Vec3(0, 0, 1);
        dir = dir.normalize();

        // ставим лицом к лицу вплотную, если там не стена
        Vec3 mid = new Vec3((pa.x + pb.x) / 2, 0, (pa.z + pb.z) / 2);
        double g = KissTimeline.gapFor(variant);
        // перестрелка: как жертва была повёрнута к зачинщику (угол от её взгляда до направления на него)
        float victimTurn = 0.0F;
        if (variant == KissVariant.SNOW) {
            Vec3 look = b.getLookAngle();
            double tx = a.getX() - b.getX(), tz = a.getZ() - b.getZ();
            victimTurn = (float) Math.atan2(look.z * tx - look.x * tz, look.x * tx + look.z * tz);
        }

        // обоих ставим на одну высоту — по тому, кто стоит выше, иначе модели «разъезжаются»
        double y = Math.max(pa.y, pb.y);
        Vec3 na = new Vec3(mid.x - dir.x * g, y, mid.z - dir.z * g);
        Vec3 nb = new Vec3(mid.x + dir.x * g, y, mid.z + dir.z * g);
        // если один стоит выше (на кровати, ступеньке), а у второго под ногами на этой высоте пусто —
        // не вешаем его в воздух: пробуем обоих на нижнюю высоту, иначе оставляем, где стояли
        if (!fits(a, na) || !fits(b, nb) || !supported(a, na) || !supported(b, nb)) {
            double low = Math.min(pa.y, pb.y);
            Vec3 la = new Vec3(na.x, low, na.z), lb = new Vec3(nb.x, low, nb.z);
            if (fits(a, la) && fits(b, lb) && supported(a, la) && supported(b, lb)) { na = la; nb = lb; }
            else { na = pa; nb = pb; }
        }
        int bedScene = 0;
        boolean aOnTop = level.getRandom().nextBoolean();
        if (variant == KissVariant.BED) {
            na = bed.posA(); nb = bed.posB();
            // сцена «сверху»: один лежит посередине кровати, второй сидит на нём верхом
            boolean wantTop = forcedBedScene != null ? forcedBedScene == 1 : level.getRandom().nextBoolean();
            if (wantTop) {
                Vec3 toHead = new Vec3(bed.facing().getStepX(), 0, bed.facing().getStepZ());
                Vec3 lie = bed.center();
                Vec3 sit = lie.subtract(toHead.scale(KissTimeline.STRADDLE_BACK));
                LivingEntity lier = aOnTop ? b : a, sitter = aOnTop ? a : b;
                if (fits(lier, lie) && fits(sitter, sit)) {
                    bedScene = 1;
                    if (aOnTop) { na = sit; nb = lie; } else { na = lie; nb = sit; }
                }
            }
        }

        Kiss k = new Kiss();
        k.variant = variant;
        k.seed = level.getRandom().nextInt();
        // счётчик поцелуев пары (только между игроками); юбилей зашиваем в seed — от него зависят тайминги
        int kissNo = 0;
        if (KissTimeline.isKiss(variant) && a instanceof ServerPlayer sa && b instanceof ServerPlayer sb) {
            kissNo = KissCounts.get(server).increment(sa.getUUID(), sb.getUUID());
            k.seed = KissTimeline.withTier(k.seed, KissTimeline.tierFor(kissNo));
        }
        if (variant == KissVariant.BED) k.seed = KissTimeline.withBedScene(k.seed, bedScene);
        k.aOnTop = aOnTop;
        k.bed = variant == KissVariant.BED ? bed.head() : BlockPos.ZERO;
        k.level = level;
        k.a = a.getUUID(); k.b = b.getUUID(); k.aId = a.getId(); k.bId = b.getId();
        k.posA = na; k.posB = nb;
        k.mid = new Vec3((na.x + nb.x) / 2, (na.y + nb.y) / 2, (na.z + nb.z) / 2);
        Vec3 face = new Vec3(nb.x - na.x, 0, nb.z - na.z);
        if (face.lengthSqr() < 1.0E-4) face = dir;
        face = face.normalize();
        k.yawA = (float) Math.toDegrees(Math.atan2(-face.x, face.z));
        k.yawB = k.yawA + 180.0F;
        if (variant == KissVariant.BED) {
            // на кровати смотрим «вдоль» неё, головой к изголовью
            k.yawA = k.yawB = bed.facing().getOpposite().toYRot();
            if (bedScene == 1) {                      // сидящий смотрит к изголовью — на лицо лежащего
                if (aOnTop) k.yawA = bed.facing().toYRot(); else k.yawB = bed.facing().toYRot();
            }
        }

        place(a, na, k.yawA);
        place(b, nb, k.yawB);

        ACTIVE.add(k);
        BUSY.add(k.a);
        BUSY.add(k.b);

        if (variant == KissVariant.SNOW) {
            // укрытие: сначала для того, в кого попали первым; если ему негде — для второго
            Vec3 c = findCover(level, b, k.posB, k.posA);
            if (c != null) { k.coverWho = 1; k.cover = c; }
            else if ((c = findCover(level, a, k.posA, k.posB)) != null) { k.coverWho = 0; k.cover = c; }
        }

        // u — направление от центра к «отправителю»: его сторона снимается первой
        KissStartPayload payload = new KissStartPayload(k.aId, k.bId, k.mid.x, k.mid.y, k.mid.z, (float) -face.x, (float) -face.z,
                variant.ordinal(), k.bed, k.aOnTop, k.seed,
                k.coverWho, k.cover.x, k.cover.y, k.cover.z, victimTurn, 0);
        k.startPayload = payload;
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(a, payload);
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(b, payload);
        if (kissNo > 0) Celebrations.start(level, k.mid, kissNo, variant, k.seed, (ServerPlayer) a, (ServerPlayer) b);
    }

    private static void place(LivingEntity e, Vec3 pos, float yaw) {
        e.setDeltaMovement(Vec3.ZERO);
        if (e instanceof ServerPlayer p) {
            p.connection.teleport(pos.x, pos.y, pos.z, yaw, 0.0F);
        } else {
            e.moveTo(pos.x, pos.y, pos.z, yaw, 0.0F);
            e.setYHeadRot(yaw);
            e.setYBodyRot(yaw);
        }
    }

    private static boolean fits(LivingEntity e, Vec3 pos) {
        return e.level().noCollision(e, e.getBoundingBox().move(pos.subtract(e.position())));
    }

    /** Есть ли опора под ногами (блок в 0.1 ниже), чтобы не ставить в воздух. */
    private static boolean supported(LivingEntity e, Vec3 pos) {
        return !e.level().noCollision(e, e.getBoundingBox().move(pos.subtract(e.position())).move(0, -0.1, 0));
    }

    // ---------- идущие поцелуи ----------
    private static void tickKisses(MinecraftServer server) {
        Iterator<Kiss> it = ACTIVE.iterator();
        while (it.hasNext()) {
            Kiss k = it.next();
            k.ticks++;
            LivingEntity a = findLiving(server, k.level, k.a);
            LivingEntity b = findLiving(server, k.level, k.b);
            boolean broken = a == null || b == null || !a.isAlive() || !b.isAlive()
                    || a.level() != k.level || b.level() != k.level
                    || a.isSpectator() || b.isSpectator();                 // кто-то ушёл в наблюдателя
            if (broken || k.ticks >= KissTimeline.timing(k.variant, k.seed).total()) {
                it.remove();
                finish(k, a, b, broken);
                continue;
            }
            hold(a, k.posA, k.yawA);
            hold(b, k.posB, k.yawB);
            tickSkip(k, a, b);
            if (k.variant.isAction() && k.variant != KissVariant.PAT && k.ticks == KissTimeline.timing(k.variant, k.seed).switchAt()) {
                handOver(k, a, b);
            }
            effects(k);
        }
    }

    private static LivingEntity findLiving(MinecraftServer server, ServerLevel level, UUID id) {
        ServerPlayer p = server.getPlayerList().getPlayer(id);
        if (p != null) return p;
        return level.getEntity(id) instanceof LivingEntity le ? le : null;
    }

    private static void hold(LivingEntity e, Vec3 pos, float yaw) {
        boolean drifted = e.position().distanceToSqr(pos) > 0.0025;
        if (e instanceof ServerPlayer) {
            e.setDeltaMovement(Vec3.ZERO);
            if (drifted) place(e, pos, yaw); // игрока телепортируем, только если сдвинулся
        } else {
            place(e, pos, yaw);              // бота просто держим на месте каждый тик
        }
    }

    private static void effects(Kiss k) {
        int t = k.ticks;
        ServerLevel level = k.level;
        double x = k.mid.x, y = k.mid.y, z = k.mid.z;
        KissTimeline.Timing tm = KissTimeline.timing(k.variant, k.seed);
        if (k.variant == KissVariant.FLOWER_KISS && t == KissTimeline.FLOWER_KISS_AT + 6) {
            level.playSound(null, x, y + 1.6, z, KissMod.KISS_SOUND.get(), SoundSource.PLAYERS, 0.9F, 1.15F);
            level.sendParticles(ParticleTypes.HEART, x, y + 2.0, z, 4, 0.25, 0.1, 0.25, 0.0);
        }
        if (k.variant == KissVariant.FLOWER || k.variant == KissVariant.FLOWER_KISS) {
            if (t == tm.shot1Start()) level.playSound(null, x, y + 1.6, z, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 0.8F, 1.4F);
            if (t == tm.switchAt()) {
                level.playSound(null, k.posB.x, k.posB.y + 1.4, k.posB.z, SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.6F, 1.3F);
                level.sendParticles(ParticleTypes.HEART, k.posB.x, k.posB.y + 2.1, k.posB.z, 3, 0.25, 0.1, 0.25, 0.0);
            }
            if (t > tm.switchAt() + 10 && t < tm.fadeOutStart() && t % 15 == 0) {
                level.sendParticles(ParticleTypes.HEART, k.posB.x, k.posB.y + 2.2, k.posB.z, 1, 0.2, 0.08, 0.2, 0.0);
            }
            return;
        }
        if (k.variant == KissVariant.FOOD_JOY) {
            Vec3 r = k.posB;
            if (t == tm.shot1Start()) level.playSound(null, x, y + 1.6, z, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 0.8F, 1.4F);
            if (t == KissTimeline.JOY_SURPRISE) level.playSound(null, r.x, r.y + 1.6, r.z, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 1.0F, 2.0F);
            if (t == tm.switchAt()) level.playSound(null, x, y + 1.3, z, SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.7F, 1.2F);
            if (t > KissTimeline.JOY_STEP_BACK_END && t < KissTimeline.JOY_SPIN_END && t % 8 == 0) {
                float pitch = 0.8F + ((t / 8) % 5) * 0.2F; // весёлая «гамма»
                level.playSound(null, r.x, r.y + 1.6, r.z, SoundEvents.NOTE_BLOCK_PLING.value(), SoundSource.PLAYERS, 0.6F, pitch);
                level.sendParticles(ParticleTypes.HAPPY_VILLAGER, r.x, r.y + 2.2, r.z, 3, 0.4, 0.2, 0.4, 0.0);
            }
            if (t == KissTimeline.JOY_KISS + 4) {
                level.playSound(null, x, y + 1.6, z, KissMod.KISS_SOUND.get(), SoundSource.PLAYERS, 1.0F, 1.1F);
                level.sendParticles(ParticleTypes.HEART, x, y + 2.0, z, 4, 0.3, 0.12, 0.3, 0.0);
            }
            return;
        }
        if (k.variant == KissVariant.FOOD_FEED) {
            Vec3 ab = k.posB.subtract(k.posA);
            Vec3 dir = new Vec3(ab.x, 0, ab.z).normalize();               // от первого ко второму
            if (t == tm.shot1Start()) level.playSound(null, x, y + 1.6, z, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 0.8F, 1.5F);
            if (t == tm.switchAt()) level.playSound(null, x, y + 1.3, z, SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.6F, 1.3F);
            if (t == KissTimeline.FEED_KISS + 2) {
                level.playSound(null, x, y + 1.6, z, KissMod.KISS_SOUND.get(), SoundSource.PLAYERS, 0.9F, 1.15F);
                level.sendParticles(ParticleTypes.HEART, x, y + 2.0, z, 3, 0.25, 0.1, 0.25, 0.0);
            }
            if (t == KissTimeline.FEED_SPIN) level.playSound(null, x, y + 1.4, z, SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, 0.5F, 1.7F);
            // сидят: второй между ног первого, рот — чуть впереди него
            Vec3 seat = k.posA.add(dir.scale(KissTimeline.SIT_FRONT));
            Vec3 mouth = seat.add(dir.scale(0.28)).add(0, 1.45 - KissTimeline.SIT_DROP_FRONT, 0);
            for (int bite : KissTimeline.FEED_BITES) {
                if (t == bite) {
                    level.playSound(null, mouth.x, mouth.y, mouth.z, SoundEvents.GENERIC_EAT, SoundSource.PLAYERS, 0.7F, 1.1F);
                    if (!k.gift.isEmpty()) {
                        level.sendParticles(new net.minecraft.core.particles.ItemParticleOption(ParticleTypes.ITEM, k.gift),
                                mouth.x, mouth.y, mouth.z, 6, 0.08, 0.08, 0.08, 0.05);
                    }
                }
            }
            if (t == 222) level.playSound(null, mouth.x, mouth.y, mouth.z, SoundEvents.PLAYER_BURP, SoundSource.PLAYERS, 0.4F, 1.4F);
            if (t > KissTimeline.FEED_CUT + 6 && t < tm.fadeOutStart() && t % 10 == 0) {
                level.sendParticles(ParticleTypes.HEART, seat.x, seat.y + 1.5, seat.z, 1, 0.3, 0.1, 0.3, 0.0);
            }
            return;
        }
        if (k.variant == KissVariant.FOOD_BAD) {
            Vec3 r = k.posB;
            Vec3 away = k.posB.subtract(k.posA);
            away = new Vec3(away.x, 0, away.z).normalize();
            if (t == tm.shot1Start()) level.playSound(null, x, y + 1.6, z, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 0.8F, 1.4F);
            if (t == tm.switchAt()) level.playSound(null, x, y + 1.3, z, SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.6F, 1.2F);
            if (t == KissTimeline.BAD_SNIFF) level.playSound(null, r.x, r.y + 1.6, r.z, SoundEvents.FOX_SNIFF, SoundSource.PLAYERS, 0.8F, 1.2F);
            if (t == KissTimeline.BAD_GRIMACE) level.playSound(null, r.x, r.y + 1.6, r.z, SoundEvents.VILLAGER_NO, SoundSource.PLAYERS, 0.8F, 1.4F);
            if (t == KissTimeline.BAD_THROW) {
                level.playSound(null, r.x, r.y + 1.6, r.z, SoundEvents.SNOWBALL_THROW, SoundSource.PLAYERS, 0.7F, 0.7F);
                if (!k.thrown.isEmpty()) {
                    // выкидывает через плечо — подальше от того, кто угостил
                    ItemEntity item = new ItemEntity(level, r.x, r.y + 1.6, r.z, k.thrown);
                    item.setDeltaMovement(away.x * 0.35, 0.3, away.z * 0.35);
                    item.setPickUpDelay(40);
                    level.addFreshEntity(item);
                    k.thrown = ItemStack.EMPTY;
                }
            }
            if (t == KissTimeline.BAD_TURN + 4 || t == KissTimeline.BAD_TURN + 30 || t == KissTimeline.BAD_TURN + 62) {
                level.playSound(null, r.x, r.y + 1.6, r.z, SoundEvents.VILLAGER_NO, SoundSource.PLAYERS, 0.6F, 1.3F);
                level.sendParticles(ParticleTypes.ANGRY_VILLAGER, r.x, r.y + 2.1, r.z, 2, 0.2, 0.1, 0.2, 0.0);
            }
            return;
        }
        if (k.variant == KissVariant.FOOD_HAND) {
            Vec3 dir = k.posA.subtract(k.posB).normalize();
            Vec3 mouthB = k.posB.add(dir.scale(0.3)).add(0, 1.45, 0), mouthA = k.posA.add(dir.scale(-0.3)).add(0, 1.45, 0);
            boolean biteB = t == 34 || t == 44 || t == 54 || t == 74 || t == 100; // кусает только тот, кого угостили
            if (biteB) {
                Vec3 m = mouthB;
                level.playSound(null, m.x, m.y, m.z, SoundEvents.GENERIC_EAT, SoundSource.PLAYERS, 0.7F, 1.1F);
                if (!k.gift.isEmpty()) {
                    level.sendParticles(new net.minecraft.core.particles.ItemParticleOption(ParticleTypes.ITEM, k.gift),
                            m.x, m.y, m.z, 6, 0.08, 0.08, 0.08, 0.05);
                }
            }
            if (t == 128) level.playSound(null, k.posB.x, k.posB.y + 1.5, k.posB.z, SoundEvents.PLAYER_BURP, SoundSource.PLAYERS, 0.4F, 1.4F);
            if (t > 112 && t < tm.fadeOutStart() && t % 6 == 0) {
                level.sendParticles(ParticleTypes.HEART, x, y + 2.1, z, 1, 0.35, 0.1, 0.35, 0.0);
            }
            return;
        }
        if (k.variant == KissVariant.GIVE) {
            if (t == tm.switchAt()) level.playSound(null, x, y + 1.2, z, SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.7F, 1.0F);
            return;
        }
        if (k.variant == KissVariant.SNOW) {
            // перестрелка: броски по очереди
            int[][] plan = KissTimeline.snowThrows(k.seed, k.coverWho);
            for (int i = 0; i < plan.length; i++) {
                int[] th = plan[i];
                SnowFlight.Flight f = SnowFlight.get(level, k.seed, i, th, k.coverWho, k.posA, k.posB, k.cover);
                if (t == th[0]) level.playSound(null, f.from().x, f.from().y, f.from().z, SoundEvents.SNOWBALL_THROW, SoundSource.PLAYERS, 0.8F, 0.9F + 0.1F * th[1]);
                if (t == th[0] + (int) Math.ceil(SnowFlight.FLIGHT * f.impactS())) {
                    Vec3 at = f.blocked() ? f.impact() : f.to();
                    boolean hit = !f.blocked() && th[2] == 0;
                    level.playSound(null, at.x, at.y, at.z, SoundEvents.SNOW_BREAK, SoundSource.PLAYERS, hit ? 1.0F : 0.7F, hit ? 1.2F : 1.4F);
                    level.sendParticles(ParticleTypes.ITEM_SNOWBALL, at.x, at.y, at.z, hit ? 10 : 8, 0.2, 0.15, 0.2, 0.05);
                }
            }
            // перезарядка: наклонились к снегу — крошки и хруст
            for (int who = 0; who <= 1; who++) {
                for (double[] sc : KissTimeline.snowScoops(plan, who)) {
                    if (t == (int) ((sc[0] + sc[1]) / 2)) {
                        Vec3 at = k.posOf(who, t);
                        level.playSound(null, at.x, at.y, at.z, SoundEvents.SNOW_STEP, SoundSource.PLAYERS, 0.8F, 1.1F);
                        level.sendParticles(new net.minecraft.core.particles.BlockParticleOption(ParticleTypes.BLOCK,
                                        net.minecraft.world.level.block.Blocks.SNOW_BLOCK.defaultBlockState()),
                                at.x, at.y + 0.15, at.z, 8, 0.2, 0.05, 0.2, 0.05);
                    }
                }
            }
            // снегопад всю сцену
            if (t % 2 == 0 && t < tm.shot2End()) {
                level.sendParticles(ParticleTypes.SNOWFLAKE, x, y + 4.5, z, 14, 5.0, 0.6, 5.0, 0.0);
            }
            // снежный покров: растёт в начале, тает к концу
            if (t > tm.shot1Start() && t < tm.total() / 2) growSnow(k, 2);
            if (t >= tm.fadeOutStart() - 14) meltSnow(k, 4);
            return;
        }
        if (k.variant == KissVariant.PAT) {
            // мягкие «хлоп-хлоп» в такт руке и пара сердечек над головой того, кого гладят
            if (t == tm.shot1Start()) level.playSound(null, x, y + 1.6, z, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 0.8F, 1.6F);
            if (t > tm.shot1Start() + 6 && t < tm.fadeOutStart() && t % 10 == 0) {
                level.playSound(null, k.posB.x, k.posB.y + 1.9, k.posB.z, SoundEvents.WOOL_STEP, SoundSource.PLAYERS, 0.5F, 1.5F);
            }
            if (t > tm.shot1Start() && t < tm.shot2End() && t % 12 == 0) {
                level.sendParticles(ParticleTypes.HEART, k.posB.x, k.posB.y + 2.25, k.posB.z, 1, 0.2, 0.08, 0.2, 0.0);
            }
            return;
        }
        if (t == tm.shot1Start() || t == tm.switchAt()) {
            level.playSound(null, x, y + 1.6, z, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 1.2F, 1.3F);
        }
        if (t == tm.shot1Start() + 8 || t == tm.switchAt() + 10) {
            level.playSound(null, x, y + 1.6, z, KissMod.KISS_SOUND.get(), SoundSource.PLAYERS, 1.0F,
                    t < tm.switchAt() ? 1.0F : 1.12F);
        }
        if (t > tm.shot1Start() && t < tm.shot2End() && t % 5 == 0) {
            level.sendParticles(ParticleTypes.HEART, x, y + 1.95, z, 1, 0.3, 0.12, 0.3, 0.0);
        }
    }

    /**
     * Укрытие для перестрелки: клетка в радиусе 5, где можно стоять (2 блока свободно, есть пол), до которой
     * можно добежать, и у которой со стороны соперника стоит твёрдый блок (стенка высотой 1–2).
     */
    private static Vec3 findCover(ServerLevel level, LivingEntity runner, Vec3 runnerPos, Vec3 enemyPos) {
        BlockPos start = BlockPos.containing(runnerPos);
        Vec3 best = null;
        double bestDist = Double.MAX_VALUE;
        int r = (int) KissTimeline.COVER_RADIUS;
        for (int dx = -r; dx <= r; dx++) for (int dz = -r; dz <= r; dz++) for (int dy = -1; dy <= 1; dy++) {
            BlockPos p = start.offset(dx, dy, dz);
            Vec3 c = new Vec3(p.getX() + 0.5, p.getY(), p.getZ() + 0.5);
            double d = c.distanceTo(runnerPos);
            if (d < 1.5 || d > KissTimeline.COVER_RADIUS || d >= bestDist) continue;
            if (c.distanceTo(enemyPos) < 3.0) continue;                         // не прятаться прямо у соперника
            if (!passable(level, p) || !standable(level, p)) continue;
            double ex = enemyPos.x - c.x, ez = enemyPos.z - c.z;               // сторона соперника
            Direction toEnemy = Math.abs(ex) > Math.abs(ez) ? (ex > 0 ? Direction.EAST : Direction.WEST)
                    : (ez > 0 ? Direction.SOUTH : Direction.NORTH);
            if (empty(level, p.relative(toEnemy))) continue;                    // нужна стенка между нами
            if (!reachableTo(level, start, p)) continue;
            best = c;
            bestDist = d;
        }
        return best;
    }

    /** Поиск в ширину: можно ли дойти от from до goal по клеткам высотой 2 с полом. */
    private static boolean reachableTo(ServerLevel level, BlockPos from, BlockPos goal) {
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        Set<BlockPos> seen = new HashSet<>();
        queue.add(from);
        seen.add(from);
        while (!queue.isEmpty() && seen.size() < 600) {
            BlockPos cur = queue.poll();
            if (cur.equals(goal)) return true;
            for (Direction d : Direction.Plane.HORIZONTAL) {
                for (int dy : new int[]{0, 1, -1}) {
                    BlockPos n = cur.relative(d).above(dy);
                    if (Math.abs(n.getX() - from.getX()) > 9 || Math.abs(n.getZ() - from.getZ()) > 9) continue;
                    if (seen.contains(n) || !passable(level, n) || !standable(level, n)) continue;
                    if (dy == 1 && !empty(level, cur.above(2))) continue;
                    seen.add(n);
                    queue.add(n);
                    break;
                }
            }
        }
        return false;
    }

    /** Ставим немного снега (1 слой) рядом с парой — только в пустые места, где снег может лежать. */
    private static void growSnow(Kiss k, int tries) {
        ServerLevel level = k.level;
        int r = KissTimeline.SNOW_LAYER_RADIUS;
        BlockPos c = BlockPos.containing(k.mid);
        net.minecraft.world.level.block.state.BlockState layer = net.minecraft.world.level.block.Blocks.SNOW.defaultBlockState();
        for (int i = 0; i < tries; i++) {
            int dx = level.getRandom().nextInt(2 * r + 1) - r, dz = level.getRandom().nextInt(2 * r + 1) - r;
            if (dx * dx + dz * dz > r * r) continue;
            for (int dy = 2; dy >= -2; dy--) {
                BlockPos p = c.offset(dx, dy, dz);
                if (!level.getBlockState(p).isAir() || !level.getBlockState(p.below()).isFaceSturdy(level, p.below(), Direction.UP)) continue;
                if (!layer.canSurvive(level, p)) break;
                level.setBlock(p, layer, 3);
                k.snow.add(p.immutable());
                break;
            }
        }
    }

    /** Убираем свой снег — только если там всё ещё он (игрок мог что-то поменять). */
    private static void meltSnow(Kiss k, int count) {
        for (int i = 0; i < count && !k.snow.isEmpty(); i++) {
            BlockPos p = k.snow.remove(k.snow.size() - 1);
            if (k.level.getBlockState(p).is(net.minecraft.world.level.block.Blocks.SNOW)) {
                k.level.removeBlock(p, false);
            }
        }
    }

    /** Передаём предмет в момент switchAt. Берём из того же слота и только если там то же самое — без дюпа. */
    private static void handOver(Kiss k, LivingEntity a, LivingEntity b) {
        if (k.giftDone || k.gift.isEmpty() || !(a instanceof ServerPlayer giver)) return;
        k.giftDone = true;
        Inventory inv = giver.getInventory();
        ItemStack inSlot = inv.getItem(k.giftSlot);
        if (inSlot.isEmpty() || !ItemStack.isSameItemSameComponents(inSlot, k.gift)) return;
        int n = k.variant == KissVariant.GIVE ? inSlot.getCount() : 1; // предмет — всей стопкой; цветок/снежок/еда — один
        ItemStack given = inSlot.split(n);
        inv.setChanged();
        if (k.variant == KissVariant.SNOW || b == null) return;      // снежок «улетел» и рассыпался
        if (k.variant == KissVariant.FOOD_BAD) { k.thrown = given; return; } // через пару секунд — выкинет
        if (k.variant == KissVariant.FOOD_FEED || k.variant == KissVariant.FOOD_HAND) {
            // съели: сытость — тому, кого угощали: сытость — тому, кого кормили
            net.minecraft.world.food.FoodProperties food = given.get(net.minecraft.core.component.DataComponents.FOOD);
            if (food != null && b instanceof ServerPlayer tp) tp.getFoodData().eat(food);
            return;
        }
        if (b instanceof ServerPlayer tp) {
            Inventory ti = tp.getInventory();
            if (ti.getSelected().isEmpty()) ti.setItem(ti.selected, given); // прямо в пустую руку
            else if (!ti.add(given)) tp.drop(given, false);                 // нет места — к ногам
        } else {
            k.level.addFreshEntity(new ItemEntity(k.level, b.getX(), b.getY() + 0.3, b.getZ(), given)); // боту — к ногам
        }
    }

    private static void finish(Kiss k, LivingEntity a, LivingEntity b, boolean aborted) {
        meltSnow(k, Integer.MAX_VALUE); // никакого снега после сцены
        if (!k.thrown.isEmpty()) {     // «Фу!» прервали до броска — еда всё равно не пропадает
            Vec3 r = k.posB;
            k.level.addFreshEntity(new ItemEntity(k.level, r.x, r.y + 0.3, r.z, k.thrown));
            k.thrown = ItemStack.EMPTY;
        }
        BUSY.remove(k.a);
        BUSY.remove(k.b);
        // поцелуй — 20 с у обоих; действие по I — короткая передышка (его перезарядка у действующего — отдельно)
        int cd = k.variant.isAction() ? KissTimeline.AFTER_ACTION_BREATHER : KissTimeline.KISS_COOLDOWN_TICKS;
        COOLDOWN.put(k.a, now + cd);
        COOLDOWN.put(k.b, now + cd);
        if (k.variant == KissVariant.BED && !aborted) {
            // сначала сообщаем «лежит», потом «конец» — клиент тогда не поднимет лежащего
            boolean top = KissTimeline.bedScene(k.seed) == 1;
            // «сверху»: сидящий после сцены встаёт рядом с кроватью, лежит только нижний
            if (top && k.aOnTop) standUp(k, a); else afterBed(k, a, k.posA, k.yawA);
            if (top && !k.aOnTop) standUp(k, b); else afterBed(k, b, k.posB, k.yawB);
        }
        KissEndPayload payload = new KissEndPayload(k.aId, k.bId, aborted);
        if (a != null) PacketDistributor.sendToPlayersTrackingEntityAndSelf(a, payload);
        if (b != null) PacketDistributor.sendToPlayersTrackingEntityAndSelf(b, payload);
        // у бота нет ИИ, а значит и гравитации — ставим его на землю сами
        settleBot(k, a);
        settleBot(k, b);
    }

    private static void standUp(Kiss k, LivingEntity e) {
        if (e == null) return;
        BlockState st = k.level.getBlockState(k.bed);
        if (!(st.getBlock() instanceof BedBlock)) return;
        Vec3 up = BedBlock.findStandUpPosition(e.getType(), k.level, k.bed, st.getValue(BedBlock.FACING), e.getYRot()).orElse(null);
        if (up != null) place(e, up, e.getYRot());
    }

    private static void settleBot(Kiss k, LivingEntity e) {
        if (e == null || e instanceof ServerPlayer) return;
        Vec3 p = e.position();
        if (k.variant == KissVariant.BED) {
            BlockState st = k.level.getBlockState(k.bed);
            if (st.getBlock() instanceof BedBlock) {
                Vec3 up = BedBlock.findStandUpPosition(e.getType(), k.level, k.bed, st.getValue(BedBlock.FACING), e.getYRot())
                        .orElse(null);
                if (up != null) { e.moveTo(up.x, up.y, up.z, e.getYRot(), 0.0F); return; }
            }
        }
        net.minecraft.world.phys.BlockHitResult hit = k.level.clip(new net.minecraft.world.level.ClipContext(
                p.add(0, 0.5, 0), p.add(0, -6, 0), net.minecraft.world.level.ClipContext.Block.COLLIDER,
                net.minecraft.world.level.ClipContext.Fluid.NONE, e));
        if (hit.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK) {
            e.moveTo(p.x, hit.getLocation().y, p.z, e.getYRot(), 0.0F);
        }
    }

    // ---------- кровать ----------
    private static BedSpot findBed(ServerLevel level, LivingEntity a, LivingEntity b) {
        Vec3 mid = a.position().add(b.position()).scale(0.5);
        BlockPos c = BlockPos.containing(mid);
        BedSpot best = null;
        double bestDist = Double.MAX_VALUE;
        bedFail = "kissmod.bed.none";
        for (BlockPos p : BlockPos.betweenClosed(c.offset(-5, -2, -5), c.offset(5, 2, 5))) {
            BlockState st = level.getBlockState(p);
            if (!(st.getBlock() instanceof BedBlock)) continue;
            if (st.getValue(BedBlock.PART) != BedPart.HEAD || st.getValue(BedBlock.OCCUPIED)) continue;
            double d = Vec3.atCenterOf(p).distanceTo(mid);
            if (d > KissTimeline.BED_RADIUS) continue;

            BlockPos head = p.immutable();
            Direction facing = st.getValue(BedBlock.FACING);
            // двуспальная: рядом (сбоку) вторая кровать — та же сторона изголовья, изголовье к изголовью,
            // изножье к изножью, обе свободны. Просто касающиеся (развёрнутые, сдвинутые) не считаются.
            Direction side = facing.getClockWise();
            boolean dbl = false;
            for (Direction s2 : new Direction[]{facing.getClockWise(), facing.getCounterClockWise()}) {
                BlockPos h2 = head.relative(s2);
                BlockState st2 = level.getBlockState(h2);
                BlockState f1 = level.getBlockState(head.relative(facing.getOpposite()));
                BlockState f2 = level.getBlockState(h2.relative(facing.getOpposite()));
                if (st2.getBlock() instanceof BedBlock && st2.getValue(BedBlock.PART) == BedPart.HEAD
                        && st2.getValue(BedBlock.FACING) == facing && !st2.getValue(BedBlock.OCCUPIED)
                        && f1.getBlock() instanceof BedBlock && f1.getValue(BedBlock.PART) == BedPart.FOOT
                        && f2.getBlock() instanceof BedBlock && f2.getValue(BedBlock.PART) == BedPart.FOOT
                        && f2.getValue(BedBlock.FACING) == facing) {
                    dbl = true;
                    side = s2;
                    break;
                }
            }
            Vec3 base = new Vec3(head.getX() + 0.5, head.getY() + 0.6875, head.getZ() + 0.5);
            // у двуспальной — середина между кроватями: там места вдвое больше
            Vec3 center = dbl ? base.add(side.getStepX() * 0.5, 0, side.getStepZ() * 0.5) : base;
            // двое рядом. На одиночной раньше смещение 0.28 + полширины игрока 0.3 вылезало за край
            // кровати на 0.08 — и кровать у стены или у тумбочки никогда не подходила. Теперь, если
            // с краю тесно, кладём ближе к центру (0.2 — ровно в ширину кровати).
            Vec3 posA = null, posB = null;
            for (double off : dbl ? new double[]{0.30, 0.22} : new double[]{0.28, 0.20}) {
                Vec3 ta = center.add(side.getStepX() * off, 0, side.getStepZ() * off);
                Vec3 tb = center.add(side.getStepX() * -off, 0, side.getStepZ() * -off);
                if (fits(a, ta) && fits(b, tb)) { posA = ta; posB = tb; break; }
            }
            if (posA == null) { bedFail = "kissmod.bed.space"; continue; } // над кроватью нужно место (2 блока)
            if (!reachable(level, a.blockPosition(), head, facing)
                    && !reachable(level, b.blockPosition(), head, facing)) { bedFail = "kissmod.bed.path"; continue; } // проход 2 блока
            if (dbl) d -= 100;   // двуспальная рядом — в приоритете
            if (d >= bestDist) continue;
            best = new BedSpot(head, facing, posA, posB, center, dbl);
            bestDist = d;
        }
        return best;
    }

    /** Можно ли дойти до кровати: поиск в ширину по клеткам, где свободно 2 блока в высоту и есть пол. */
    private static boolean reachable(ServerLevel level, BlockPos from, BlockPos head, Direction facing) {
        BlockPos foot = head.relative(facing.getOpposite());
        Set<Long> goals = new HashSet<>();
        for (BlockPos bp : new BlockPos[]{head, foot}) {
            for (Direction d : Direction.Plane.HORIZONTAL) {
                BlockPos g = bp.relative(d);
                goals.add(((long) g.getX() << 32) ^ (g.getZ() & 0xffffffffL));
            }
        }
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        Set<BlockPos> seen = new HashSet<>();
        queue.add(from);
        seen.add(from);
        while (!queue.isEmpty() && seen.size() < 800) {
            BlockPos cur = queue.poll();
            long key = ((long) cur.getX() << 32) ^ (cur.getZ() & 0xffffffffL);
            if (goals.contains(key) && Math.abs(cur.getY() - head.getY()) <= 1) return true;
            for (Direction d : Direction.Plane.HORIZONTAL) {
                for (int dy : new int[]{0, 1, -1}) {
                    BlockPos n = cur.relative(d).above(dy);
                    if (Math.abs(n.getX() - head.getX()) > 8 || Math.abs(n.getZ() - head.getZ()) > 8
                            || Math.abs(n.getY() - head.getY()) > 3) continue;
                    if (seen.contains(n) || !passable(level, n) || !standable(level, n)) continue;
                    if (dy == 1 && !empty(level, cur.above(2))) continue; // шагнуть вверх — нужна голова
                    seen.add(n);
                    queue.add(n);
                    break;
                }
            }
        }
        return false;
    }

    private static boolean empty(ServerLevel level, BlockPos p) {
        return level.getBlockState(p).getCollisionShape(level, p).isEmpty();
    }

    private static boolean passable(ServerLevel level, BlockPos p) {
        return empty(level, p) && empty(level, p.above());
    }

    private static boolean standable(ServerLevel level, BlockPos p) {
        return !empty(level, p.below());
    }

    /** После поцелуя на кровати: ночью — обычный сон Minecraft, иначе остаёмся лежать. */
    private static void afterBed(Kiss k, LivingEntity e, Vec3 pos, float yaw) {
        if (!(e instanceof ServerPlayer p)) return; // бот просто встаёт
        if (trySleep(p, k.bed)) return;
        LYING.put(p.getUUID(), new Lying(k.level, k.bed, pos, yaw));
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(p, new KissLyingPayload(p.getId(), k.bed, true));
    }

    private static boolean trySleep(ServerPlayer p, BlockPos bed) {
        if (p.level().isDay()) return false;
        Either<Player.BedSleepingProblem, Unit> r = p.startSleepInBed(bed);
        return r.right().isPresent();
    }

    private static void tickLying(MinecraftServer server) {
        Iterator<Map.Entry<UUID, Lying>> it = LYING.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, Lying> en = it.next();
            Lying l = en.getValue();
            ServerPlayer p = server.getPlayerList().getPlayer(en.getKey());
            boolean bedGone = !(l.level().getBlockState(l.bed()).getBlock() instanceof BedBlock);
            if (p == null || !p.isAlive() || p.level() != l.level() || bedGone) {
                it.remove();
                if (p != null) sendLyingOff(p, l.bed());
                continue;
            }
            hold(p, l.pos(), l.yaw());
            // наступила ночь — переходим в обычный сон
            // (если не вышло — например, монстры рядом — просто лежим дальше)
            if (now % 20 == 0 && trySleep(p, l.bed())) {
                it.remove();
                sendLyingOff(p, l.bed());
            }
        }
    }

    public static void onGetUp(ServerPlayer p) {
        if (p == null) return;
        Lying l = LYING.remove(p.getUUID());
        if (l == null) return;
        sendLyingOff(p, l.bed());
        BlockState st = l.level().getBlockState(l.bed());
        Vec3 up = null;
        if (st.getBlock() instanceof BedBlock) {
            up = BedBlock.findStandUpPosition(p.getType(), l.level(), l.bed(), st.getValue(BedBlock.FACING), p.getYRot())
                    .orElse(null);
        }
        if (up == null) up = l.pos().add(0, 0.6, 0);
        p.connection.teleport(up.x, up.y, up.z, p.getYRot(), 0.0F);
    }

    private static void sendLyingOff(ServerPlayer p, BlockPos bed) {
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(p, new KissLyingPayload(p.getId(), bed, false));
    }

    /** Кто только что увидел лежащего игрока — тоже должен видеть его лёжа. */
    @SubscribeEvent
    public static void onStartTracking(PlayerEvent.StartTracking event) {
        // зритель подошёл посреди сцены — присылаем её с текущего момента (камера у него своя, обычная)
        if (event.getEntity() instanceof ServerPlayer viewer) {
            UUID id = event.getTarget().getUUID();
            for (Kiss k : ACTIVE) {
                if ((k.a.equals(id) || k.b.equals(id)) && k.startPayload != null) {
                    KissStartPayload p = k.startPayload;
                    PacketDistributor.sendToPlayer(viewer, new KissStartPayload(p.initiatorId(), p.targetId(), p.cx(), p.cy(), p.cz(),
                            p.ux(), p.uz(), p.variant(), p.bed(), p.initiatorOnTop(), p.seed(), p.coverWho(),
                            p.coverX(), p.coverY(), p.coverZ(), p.victimTurn(), k.ticks));
                }
            }
        }
        Lying l = LYING.get(event.getTarget().getUUID());
        if (l != null && event.getEntity() instanceof ServerPlayer viewer) {
            PacketDistributor.sendToPlayer(viewer, new KissLyingPayload(event.getTarget().getId(), l.bed(), true));
        }
    }

    // ---------- /kissbot ----------
    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("kissvariant")
                .requires(src -> src.hasPermission(2))
                .then(Commands.literal("random").executes(ctx -> setForced(ctx, null)))
                .then(Commands.literal("orbit").executes(ctx -> setForced(ctx, KissVariant.ORBIT)))
                .then(Commands.literal("dip").executes(ctx -> setForced(ctx, KissVariant.DIP)))
                .then(Commands.literal("bed").executes(ctx -> { forcedBedScene = null; return setForced(ctx, KissVariant.BED); }))
                .then(Commands.literal("bedside").executes(ctx -> { forcedBedScene = 0; return setForced(ctx, KissVariant.BED); }))
                .then(Commands.literal("bedtop").executes(ctx -> { forcedBedScene = 1; return setForced(ctx, KissVariant.BED); })));
        // /kisscount <игрок> <игрок> — сколько поцелуев у пары; ... set <n> — выставить (следующий будет n+1)
        event.getDispatcher().register(Commands.literal("kisscount")
                .requires(src -> src.hasPermission(2))
                .then(Commands.argument("a", net.minecraft.commands.arguments.EntityArgument.player())
                        .then(Commands.argument("b", net.minecraft.commands.arguments.EntityArgument.player())
                                .executes(ctx -> kissCount(ctx, -1))
                                .then(Commands.literal("set")
                                        .then(Commands.argument("n", com.mojang.brigadier.arguments.IntegerArgumentType.integer(0))
                                                .executes(ctx -> kissCount(ctx,
                                                        com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "n"))))))));
        event.getDispatcher().register(Commands.literal("kissbot")
                .requires(src -> src.hasPermission(2))
                .executes(ctx -> spawnBot(ctx, null))
                .then(Commands.literal("remove").executes(KissServer::removeBots))
                .then(Commands.argument("pos", Vec3Argument.vec3())
                        .executes(ctx -> spawnBot(ctx, Vec3Argument.getVec3(ctx, "pos")))));
    }

    private static int kissCount(CommandContext<CommandSourceStack> ctx, int set) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer pa = net.minecraft.commands.arguments.EntityArgument.getPlayer(ctx, "a");
        ServerPlayer pb = net.minecraft.commands.arguments.EntityArgument.getPlayer(ctx, "b");
        KissCounts counts = KissCounts.get(ctx.getSource().getServer());
        if (set >= 0) counts.set(pa.getUUID(), pb.getUUID(), set);
        int n = counts.get(pa.getUUID(), pb.getUUID());
        ctx.getSource().sendSuccess(() -> Component.translatable("kissmod.count.cmd",
                pa.getDisplayName(), pb.getDisplayName(), n), set >= 0);
        return n;
    }

    private static int setForced(CommandContext<CommandSourceStack> ctx, KissVariant v) {
        forced = v;
        if (v != KissVariant.BED) forcedBedScene = null;
        ctx.getSource().sendSuccess(() -> Component.translatable("kissmod.cmd.variant",
                v == null ? "random" : v.name().toLowerCase(Locale.ROOT)), true);
        return 1;
    }

    private static int spawnBot(CommandContext<CommandSourceStack> ctx, Vec3 pos) {
        CommandSourceStack src = ctx.getSource();
        ServerLevel level = src.getLevel();
        Entity caller = src.getEntity();
        Vec3 at = pos;
        if (at == null) {
            if (caller != null) {
                // без координат — в 2 блоках перед тобой
                Vec3 look = caller.getLookAngle();
                Vec3 flat = new Vec3(look.x, 0, look.z);
                if (flat.lengthSqr() < 1.0E-4) flat = new Vec3(0, 0, 1);
                at = caller.position().add(flat.normalize().scale(2.0));
            } else {
                at = src.getPosition();
            }
        }
        float yaw = 0.0F;
        if (caller != null) {
            Vec3 d = caller.position().subtract(at);
            if (d.x * d.x + d.z * d.z > 1.0E-4) yaw = (float) Math.toDegrees(Math.atan2(-d.x, d.z));
        }
        KissBot bot = KissMod.KISSBOT.get().create(level);
        if (bot == null) return 0;
        bot.moveTo(at.x, at.y, at.z, yaw, 0.0F);
        bot.setYHeadRot(yaw);
        bot.setYBodyRot(yaw);
        level.addFreshEntity(bot);
        Vec3 fin = at;
        src.sendSuccess(() -> Component.translatable("kissmod.cmd.spawned",
                String.format(Locale.ROOT, "%.1f %.1f %.1f", fin.x, fin.y, fin.z)), true);
        return 1;
    }

    private static int removeBots(CommandContext<CommandSourceStack> ctx) {
        int n = 0;
        for (ServerLevel level : ctx.getSource().getServer().getAllLevels()) {
            for (KissBot bot : level.getEntities(KissMod.KISSBOT.get(), e -> true)) {
                bot.discard();
                n++;
            }
        }
        int count = n;
        ctx.getSource().sendSuccess(() -> Component.translatable("kissmod.cmd.removed", count), true);
        return n;
    }

    // ---------- уборка ----------
    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        UUID id = event.getEntity().getUUID();
        TARGETING.remove(id);
        OFFERS.remove(id);
        LYING.remove(id);
        LAST_HURT.remove(id);
        PAT_COOLDOWN.remove(id);
        LAST_MSG.remove(id);
        withdrawOffersFrom(event.getEntity().getServer(), id);
    }

    /** Сервер закрывается посреди сцены — всё равно убираем свой снег до сохранения мира. */
    /** Смена режима игры. */
    @SubscribeEvent
    public static void onGameModeChange(PlayerEvent.PlayerChangeGameModeEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p)) return;
        UUID id = p.getUUID();
        if (event.getNewGameMode() == net.minecraft.world.level.GameType.SPECTATOR) {
            // наблюдатель: конус, приглашения, лёжка — всё сбрасываем (сцену прервёт tickKisses)
            TARGETING.remove(id);
            withdrawOffersFrom(p.getServer(), id);
            OFFERS.remove(id);
            Lying l = LYING.remove(id);
            if (l != null) sendLyingOff(p, l.bed());
        } else if (event.getNewGameMode() == net.minecraft.world.level.GameType.CREATIVE) {
            COOLDOWN.remove(id);
            PAT_COOLDOWN.remove(id);
        }
    }

    @SubscribeEvent
    public static void onServerStopping(net.neoforged.neoforge.event.server.ServerStoppingEvent event) {
        for (Kiss k : ACTIVE) meltSnow(k, Integer.MAX_VALUE);
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        OFFERS.clear();
        TARGETING.clear();
        COOLDOWN.clear();
        ACTIVE.clear();
        SOLOS.clear();
        BUSY.clear();
        LYING.clear();
        LAST_HURT.clear();
        PAT_COOLDOWN.clear();
        LAST_MSG.clear();
    }
}
