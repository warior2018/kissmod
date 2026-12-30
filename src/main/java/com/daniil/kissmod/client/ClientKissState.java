package com.daniil.kissmod.client;

import com.daniil.kissmod.KissCone;
import com.daniil.kissmod.KissTimeline;
import com.daniil.kissmod.KissVariant;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Pose;
import com.daniil.kissmod.net.KissTargetingPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Всё, что клиент помнит о поцелуях. */
public final class ClientKissState {
    private ClientKissState() {}

    public static long clientTicks;
    /** Нас уложили в кровать через Carry On — кнопки «Встать» нет. */
    public static boolean tucked;
    /** Кто едет с нами через Waystones (Carry On) — для подменю в окне камня. */
    public static com.daniil.kissmod.net.KissCarryInfoPayload carryInfo = new com.daniil.kissmod.net.KissCarryInfoPayload(0, java.util.List.of());

    // режим прицела (K)
    public static boolean targeting;
    public static long targetingStart;
    public static final Set<Integer> coneTargets = new HashSet<>();

    // режим поглаживания (I): одна цель — ближе всех к центру взгляда, подтверждение ЛКМ
    public static boolean patTargeting;
    public static int patTarget = -1;
    public static long patCooldownUntil;   // clientTicks — только для подсказки, решает сервер

    // входящее приглашение: мы в чьём-то конусе (живёт, пока сервер не отменит)
    public record Offer(int senderId, String name, long since) {}
    public static Offer offer;

    // своя катсцена
    public static Cutscene cutscene;
    public static Cutscene.Shot currentShot; // считается в CameraMixin каждый кадр

    // кто сейчас целуется (для наклона голов у всех, кто рядом)
    /** onTop — только для кровати: этот лежит сверху на боку. */
    public record KissPose(int partnerId, long start, boolean leader, KissVariant variant, boolean onTop, int seed,
                           int coverWho, net.minecraft.world.phys.Vec3 cover, float victimTurn) {}
    public static final Map<Integer, KissPose> poses = new HashMap<>();

    /** Кто сейчас ест/пьёт «на себя». */
    public record Solo(KissVariant kind, int seed, long start) {}
    public static final Map<Integer, Solo> solos = new HashMap<>();
    public static int localSkipTicks;   // зритель «на себя» выходит из катсцены сам (Shift 1 с)

    // кто сейчас «лежит» на кровати (катсцена BED или лежание днём после неё)
    public static final Map<Integer, BlockPos> sleepOverride = new HashMap<>();
    public static final Set<Integer> lying = new HashSet<>(); // лежат днём после поцелуя
    public static boolean getUpSent;
    public static boolean getUpArmed;   // Shift отпустили хотя бы раз, пока лежим

    // пропуск катсцены (Shift у обоих)
    public static boolean skipMeHolds, skipPartnerHolds;
    public static int skipProgress;          // от сервера, 0..SKIP_HOLD_TICKS
    public static long skipProgressAt;       // clientTicks, когда пришло
    public static boolean skipSent;          // что мы последнее отправили серверу
    private static boolean weFroze;     // это мы выключили гравитацию локальному игроку

    /** Хоть какой-то конус включён (поцелуй или поглаживание) — тень, камера за плечом. */
    public static boolean anyCone() {
        return targeting || patTargeting;
    }

    public static void startPatTargeting() {
        if (targeting) stopTargeting();
        patTargeting = true;
        targetingStart = clientTicks;
        updatePatTarget();
    }

    public static void stopPatTargeting() {
        patTargeting = false;
        patTarget = -1;
    }

    /** Цель поглаживания: из тех, кто в конусе, — ближе всех к центру взгляда. */
    public static void updatePatTarget() {
        patTarget = -1;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        net.minecraft.world.phys.Vec3 from = KissCone.chest(mc.player, 1.0F);
        net.minecraft.world.phys.Vec3 look = mc.player.getViewVector(1.0F);
        double best = -2;
        for (LivingEntity e : KissCone.findInCone(mc.player, mc.level, KissTimeline.CONE_RANGE, KissTimeline.CONE_HALF_ANGLE)) {
            double c = e.getEyePosition().subtract(from).normalize().dot(look);
            if (c > best) { best = c; patTarget = e.getId(); }
        }
    }

    public static void startTargeting() {
        if (patTargeting) stopPatTargeting();
        targeting = true;
        targetingStart = clientTicks;
        updateCone();
        send(true);
    }

    public static void stopTargeting() {
        if (targeting) send(false);
        targeting = false;
        coneTargets.clear();
    }

    private static void send(boolean on) {
        if (Minecraft.getInstance().getConnection() != null) {
            PacketDistributor.sendToServer(new KissTargetingPayload(on));
        }
    }

    public static void updateCone() {
        coneTargets.clear();
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        for (LivingEntity e : KissCone.findInCone(mc.player, mc.level, KissTimeline.CONE_RANGE, KissTimeline.CONE_HALF_ANGLE)) {
            coneTargets.add(e.getId());
        }
    }

    public static void addPose(int entityId, int partnerId, boolean leader, KissVariant variant, boolean onTop, int seed,
                               int coverWho, net.minecraft.world.phys.Vec3 cover, float victimTurn, long start) {
        KissPose old = poses.get(entityId);
        if (old != null && old.partnerId() == partnerId && clientTicks - old.start() < KissTimeline.TOTAL + 120) return;
        poses.put(entityId, new KissPose(partnerId, start, leader, variant, onTop, seed, coverWho, cover, victimTurn));
    }

    /** Насколько сильно наклонить голову/тело (0..1). */
    public static float leanAmount(Entity entity, float partialTick) {
        KissPose pose = poses.get(entity.getId());
        if (pose == null) return 0.0F;
        double e = (clientTicks - pose.start()) + partialTick;
        KissTimeline.Timing tm = KissTimeline.timing(pose.variant(), pose.seed());
        double in = (e - (tm.shot1Start() - 2)) / 10.0;
        double out = (tm.shot2End() - e) / 10.0;
        double a = Mth.clamp(Math.min(in, out), 0.0, 1.0);
        return (float) (a * a * (3.0 - 2.0 * a));
    }

    /**
     * Пока идёт катсцена или лежим на кровати — клиент не должен сам «ронять» игрока:
     * иначе гравитация тянет вниз, а сервер телепортирует обратно вверх, и персонаж дёргается.
     */
    public static void updateFreeze() {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null) { weFroze = false; return; }
        boolean frozen = cutscene != null || meLying();
        if (frozen) {
            if (!p.isNoGravity()) { p.setNoGravity(true); weFroze = true; }
            p.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
            p.fallDistance = 0.0F;
        } else if (weFroze) {
            p.setNoGravity(false);
            weFroze = false;
        }
    }

    /** Насколько (0..1) включена поза «на себя». */
    public static float soloAmount(Solo so, float pt) {
        KissTimeline.Timing tm = KissTimeline.timing(so.kind(), so.seed());
        double e = (clientTicks - so.start()) + pt;
        double a = Mth.clamp(Math.min((e - (tm.shot1Start() - 2)) / 10.0, (tm.shot2End() - e) / 10.0), 0.0, 1.0);
        return (float) (a * a * (3.0 - 2.0 * a));
    }

    /** Румянец (0..1): у кого и насколько краснеют щёки в сцене. */
    public static float blush(Entity entity, float pt) {
        Solo so = solos.get(entity.getId());
        if (so != null) {
            double e = (clientTicks - so.start()) + pt;
            int burp = KissTimeline.selfPlan(so.seed()).burp();
            return (float) Mth.clamp((e - burp - 2) / 6.0, 0.0, 1.0) * soloAmount(so, pt);  // после отрыжки — очень красный
        }
        KissPose pose = poses.get(entity.getId());
        if (pose == null) return 0.0F;
        float a = leanAmount(entity, pt);
        if (a <= 0.0F) return 0.0F;
        double e = (clientTicks - pose.start()) + pt;
        KissTimeline.Timing tm = KissTimeline.timing(pose.variant(), pose.seed());
        double after = Mth.clamp((e - tm.switchAt()) / 10.0, 0.0, 1.0);          // после передачи / первого «чмока»
        double afterKiss = Mth.clamp((e - (tm.shot1Start() + 8)) / 10.0, 0.0, 1.0);
        float v = switch (pose.variant()) {
            case FLOWER -> pose.leader() ? 0.35F : (float) (0.4 + 0.6 * after);  // получатель — ярко
            case FLOWER_KISS -> pose.leader()
                    ? (float) (0.35 + 0.55 * Mth.clamp((e - KissTimeline.FLOWER_KISS_AT) / 8.0, 0, 1)) // поцеловали — краснеет
                    : (float) (0.4 + 0.6 * after);
            case ORBIT, DIP, BED -> (float) (0.75 * afterKiss);
            case PAT -> pose.leader() ? 0.2F : 0.8F;
            case FOOD_JOY -> pose.leader() ? (float) (0.6 * Mth.clamp((e - KissTimeline.JOY_KISS) / 8.0, 0, 1))
                    : (float) (0.9 * Mth.clamp((e - KissTimeline.JOY_KISS) / 8.0, 0, 1));
            case FOOD_FEED -> pose.leader() ? 0.4F : (float) (0.3 + 0.6 * Mth.clamp((e - KissTimeline.FEED_KISS) / 6.0, 0, 1));
            case FOOD_HAND -> 0.4F;
            default -> 0.0F; // снежки, «Фу!», передача предмета — без румянца
        };
        return v * a;
    }

    /** Держим локального игрока лицом к партнёру, пока идёт катсцена. */
    public static void lockPlayer() {
        LocalPlayer p = Minecraft.getInstance().player;
        if (cutscene == null || p == null) return;
        float y = cutscene.lockYaw;
        p.setYRot(y); p.yRotO = y;
        p.setXRot(0.0F); p.xRotO = 0.0F;
        p.setYHeadRot(y); p.yHeadRotO = y;
        p.yBodyRot = y; p.yBodyRotO = y;
    }

    /** Позиция камеры «за плечом» в режиме конуса (плавно отъезжает при включении). */
    public static net.minecraft.world.phys.Vec3 shoulderCamera(Entity entity, float pt) {
        net.minecraft.world.phys.Vec3 eye = entity.getEyePosition(pt);
        net.minecraft.world.phys.Vec3 look = entity.getViewVector(pt);
        net.minecraft.world.phys.Vec3 right = look.cross(new net.minecraft.world.phys.Vec3(0, 1, 0));
        right = right.lengthSqr() < 1.0E-6 ? new net.minecraft.world.phys.Vec3(1, 0, 0) : right.normalize();
        float k = Mth.clamp((clientTicks - targetingStart + pt) / 6.0F, 0.0F, 1.0F);
        k = k * k * (3.0F - 2.0F * k);
        net.minecraft.world.phys.Vec3 want = eye.add(look.scale(-2.8 * k)).add(right.scale(0.85 * k)).add(0, 0.3 * k, 0);
        net.minecraft.world.phys.BlockHitResult hit = entity.level().clip(new net.minecraft.world.level.ClipContext(
                eye, want, net.minecraft.world.level.ClipContext.Block.VISUAL, net.minecraft.world.level.ClipContext.Fluid.NONE, entity));
        if (hit.getType() != net.minecraft.world.phys.HitResult.Type.MISS) {
            net.minecraft.world.phys.Vec3 d = want.subtract(eye);
            double dist = hit.getLocation().distanceTo(eye);
            want = eye.add(d.normalize().scale(Math.max(0.0, dist - 0.2)));
        }
        return want;
    }

    /** Держим «лежачую» позу (кровать) на клиенте: позиция кровати + поза SLEEPING. */
    public static void applySleepOverrides() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        for (Map.Entry<Integer, BlockPos> en : sleepOverride.entrySet()) {
            if (!(mc.level.getEntity(en.getKey()) instanceof LivingEntity le)) continue;
            if (!le.getSleepingPos().map(en.getValue()::equals).orElse(false)) {
                // ванильный setSleepingPos переносит тело в центр кровати — а сервер положил нас в своё место
                // (рядом с партнёром, посередине двуспальной). Возвращаем позицию, где мы уже стоим.
                net.minecraft.world.phys.Vec3 keep = le.position();
                le.setSleepingPos(en.getValue());
                le.setPos(keep.x, keep.y, keep.z);
            }
            if (le.getPose() != Pose.SLEEPING) le.setPose(Pose.SLEEPING);
        }
    }

    public static void setSleepOverride(int entityId, BlockPos bed) {
        sleepOverride.put(entityId, bed);
        applySleepOverrides();
    }

    public static void clearSleepOverride(int entityId) {
        if (sleepOverride.remove(entityId) == null) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null && mc.level.getEntity(entityId) instanceof LivingEntity le) {
            le.clearSleepingPos();
            le.setPose(Pose.STANDING);
        }
    }

    public static boolean meLying() {
        Minecraft mc = Minecraft.getInstance();
        return mc.player != null && lying.contains(mc.player.getId());
    }

    public static void clearSkip() {
        skipMeHolds = skipPartnerHolds = false;
        skipProgress = 0;
        skipSent = false;
    }

    public static void reset() {
        tucked = false;
        carryInfo = new com.daniil.kissmod.net.KissCarryInfoPayload(0, java.util.List.of());
        clearSkip();
        solos.clear();
        localSkipTicks = 0;
        patTargeting = false;
        patTarget = -1;
        weFroze = false;
        sleepOverride.clear();
        lying.clear();
        getUpSent = false;
        targeting = false;
        coneTargets.clear();
        offer = null;
        cutscene = null;
        currentShot = null;
        poses.clear();
    }
}
