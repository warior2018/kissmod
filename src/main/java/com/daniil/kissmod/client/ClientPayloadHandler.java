package com.daniil.kissmod.client;

import com.daniil.kissmod.KissTimeline;
import com.daniil.kissmod.KissVariant;
import com.daniil.kissmod.net.KissLyingPayload;
import com.daniil.kissmod.net.KissSkipStatePayload;
import com.daniil.kissmod.net.KissEndPayload;
import com.daniil.kissmod.net.KissOfferCancelPayload;
import com.daniil.kissmod.net.KissOfferPayload;
import com.daniil.kissmod.net.KissStartPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;

/** Что делает клиент, когда приходят пакеты от сервера. */
public final class ClientPayloadHandler {
    private ClientPayloadHandler() {}

    public static void onOffer(KissOfferPayload p) {
        if (ClientKissState.cutscene != null) return;
        ClientKissState.offer = new ClientKissState.Offer(p.senderId(), p.senderName(), ClientKissState.clientTicks);
    }

    public static void onOfferCancel(KissOfferCancelPayload p) {
        if (ClientKissState.offer != null && ClientKissState.offer.senderId() == p.senderId()) {
            ClientKissState.offer = null;
        }
    }

    public static void onStart(KissStartPayload p) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        KissVariant variant = KissVariant.byId(p.variant());
        boolean bed = variant == KissVariant.BED;
        ClientKissState.addPose(p.initiatorId(), p.targetId(), true, variant, bed && p.initiatorOnTop(), p.seed(), p.coverWho(), coverPos(p), p.victimTurn(), ClientKissState.clientTicks - p.elapsed());
        ClientKissState.addPose(p.targetId(), p.initiatorId(), false, variant, bed && !p.initiatorOnTop(), p.seed(), p.coverWho(), coverPos(p), p.victimTurn(), ClientKissState.clientTicks - p.elapsed());
        if (variant == KissVariant.BED) {
            // «сверху»: лежит только нижний, сидящий — в обычной позе
            boolean top = KissTimeline.bedScene(p.seed()) == 1;
            if (!top || !p.initiatorOnTop()) ClientKissState.setSleepOverride(p.initiatorId(), p.bed());
            if (!top || p.initiatorOnTop()) ClientKissState.setSleepOverride(p.targetId(), p.bed());
        }

        int me = mc.player.getId();
        boolean iAmInitiator = me == p.initiatorId();
        if (variant.isAction() && iAmInitiator) {
            ClientKissState.patCooldownUntil = ClientKissState.clientTicks + KissTimeline.PAT_COOLDOWN_TICKS;
        }
        if ((iAmInitiator || me == p.targetId()) && ClientKissState.cutscene == null && p.elapsed() == 0) {
            ClientKissState.stopTargeting();
            ClientKissState.stopPatTargeting();
            ClientKissState.offer = null;
            ClientKissState.cutscene = new Cutscene(p.initiatorId(), p.targetId(), ClientKissState.clientTicks,
                    new Vec3(p.cx(), p.cy(), p.cz()), new Vec3(p.ux(), 0, p.uz()), iAmInitiator, variant, p.bed(), p.seed(), p.coverWho());
            ClientKissState.cutscene.cover = coverPos(p);
            if (variant == KissVariant.BED && KissTimeline.bedScene(p.seed()) == 1 && iAmInitiator == p.initiatorOnTop()) {
                // «сверху»: я сижу — смотрю к изголовью, на лицо лежащего
                Vec3 al = ClientKissState.cutscene.along;
                ClientKissState.cutscene.lockYaw = (float) Math.toDegrees(Math.atan2(-al.x, al.z));
            }
            ClientKissState.clearSkip();
            ClientKissState.lockPlayer();
        }
    }

    private static void shiftPoses(int a, int b, long jump) {
        ClientKissState.Solo so = ClientKissState.solos.get(a);
        if (so != null) ClientKissState.solos.put(a, new ClientKissState.Solo(so.kind(), so.seed(), so.start() - jump));
        for (int id : new int[]{a, b}) {
            ClientKissState.KissPose old = ClientKissState.poses.get(id);
            if (old != null) ClientKissState.poses.put(id, new ClientKissState.KissPose(
                    old.partnerId(), old.start() - jump, old.leader(), old.variant(), old.onTop(), old.seed(),
                    old.coverWho(), old.cover(), old.victimTurn()));
        }
    }

    private static Vec3 coverPos(KissStartPayload p) {
        return new Vec3(p.coverX(), p.coverY(), p.coverZ());
    }

    public static void onSkipState(KissSkipStatePayload p) {
        Minecraft mc = Minecraft.getInstance();
        Cutscene cs = ClientKissState.cutscene;
        if (mc.player == null) return;
        if (cs == null || cs.initiatorId != p.initiatorId() || cs.targetId != p.targetId()) {
            // мы зритель: просто перематываем позы пары к уходу в чёрное
            if (p.skipped()) {
                ClientKissState.KissPose pose = ClientKissState.poses.get(p.initiatorId());
                if (pose != null) {
                    double el = ClientKissState.clientTicks - pose.start();
                    long jump = (long) Math.ceil(KissTimeline.timing(pose.variant(), pose.seed()).fadeOutStart() - el);
                    if (jump > 0) shiftPoses(p.initiatorId(), p.targetId(), jump);
                }
                ClientKissState.Solo so = ClientKissState.solos.get(p.initiatorId());
                if (pose == null && so != null) {
                    double el = ClientKissState.clientTicks - so.start();
                    long jump = (long) Math.ceil(KissTimeline.timing(so.kind(), so.seed()).fadeOutStart() - el);
                    if (jump > 0) shiftPoses(p.initiatorId(), p.targetId(), jump);
                }
            }
            return;
        }
        boolean iAmInitiator = mc.player.getId() == p.initiatorId();
        ClientKissState.skipMeHolds = iAmInitiator ? p.initiatorHolds() : p.targetHolds();
        ClientKissState.skipPartnerHolds = iAmInitiator ? p.targetHolds() : p.initiatorHolds();
        ClientKissState.skipProgress = p.progress();
        ClientKissState.skipProgressAt = ClientKissState.clientTicks;
        if (p.skipped()) {
            // перематываем свою сцену (и позы) к уходу в чёрное — дальше всё идёт как обычно
            long jump = (long) Math.ceil(cs.tm.fadeOutStart() - cs.elapsed(0));
            if (jump > 0) {
                cs.startTick -= jump;
                shiftPoses(p.initiatorId(), p.targetId(), jump);
            }
            ClientKissState.skipProgress = 0;
        }
    }

    public static void onSolo(com.daniil.kissmod.net.KissSoloPayload p) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        KissVariant kind = KissVariant.byId(p.kind());
        long start = ClientKissState.clientTicks - p.elapsed();
        ClientKissState.solos.put(p.entityId(), new ClientKissState.Solo(kind, p.seed(), start));
        boolean me = mc.player.getId() == p.entityId();
        if (p.watch() && ClientKissState.cutscene == null) {
            ClientKissState.stopTargeting();
            ClientKissState.stopPatTargeting();
            ClientKissState.offer = null;
            Cutscene cs = new Cutscene(p.entityId(), p.entityId(), start, new Vec3(p.x(), p.y(), p.z()),
                    new Vec3(p.fx(), 0, p.fz()), true, kind, net.minecraft.core.BlockPos.ZERO, p.seed(), -1);
            if (!me) cs.lockYaw = mc.player.getYRot();   // зритель смотрит туда же, куда смотрел
            ClientKissState.cutscene = cs;
            ClientKissState.clearSkip();
            ClientKissState.localSkipTicks = 0;
            ClientKissState.lockPlayer();
        }
    }

    public static void onEnd(KissEndPayload p) {
        ClientKissState.solos.remove(p.initiatorId());
        ClientKissState.poses.remove(p.initiatorId());
        ClientKissState.poses.remove(p.targetId());
        // кто остался лежать днём — не поднимаем
        if (!ClientKissState.lying.contains(p.initiatorId())) ClientKissState.clearSleepOverride(p.initiatorId());
        if (!ClientKissState.lying.contains(p.targetId())) ClientKissState.clearSleepOverride(p.targetId());
        Cutscene cs = ClientKissState.cutscene;
        if (cs != null && cs.initiatorId == p.initiatorId() && cs.targetId == p.targetId()) {
            // если прервали посреди сцены — сразу возвращаем камеру; иначе даём доиграть выход из чёрного
            if (p.aborted() || cs.elapsed(0) < cs.tm.fadeOutStart() - 2) {
                ClientKissState.cutscene = null;
                ClientKissState.currentShot = null;
            }
        }
    }

    public static void onLying(KissLyingPayload p) {
        if (p.on()) {
            ClientKissState.lying.add(p.entityId());
            ClientKissState.setSleepOverride(p.entityId(), p.bed());
        } else {
            ClientKissState.lying.remove(p.entityId());
            ClientKissState.clearSleepOverride(p.entityId());
            Minecraft mc = Minecraft.getInstance();
            if (mc.player != null && mc.player.getId() == p.entityId()) ClientKissState.getUpSent = false;
        }
    }
}
