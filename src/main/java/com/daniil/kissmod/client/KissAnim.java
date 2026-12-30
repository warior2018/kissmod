package com.daniil.kissmod.client;

import com.daniil.kissmod.KissTimeline;
import com.daniil.kissmod.KissVariant;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;

/**
 * Процедурная анимация поцелуя (углы в радианах, как у ванильной модели).
 * xRot < 0 — рука/нога вперёд-вверх, xRot > 0 — назад.
 * «Внутрь, к центру»: правая рука yRot < 0, левая yRot > 0. «Наружу»: правая zRot > 0, левая zRot < 0.
 */
public final class KissAnim {
    private KissAnim() {}

    public static void apply(LivingEntity entity, ModelPart head, ModelPart hat, ModelPart body,
                             ModelPart rightArm, ModelPart leftArm, ModelPart rightLeg, ModelPart leftLeg) {
        ClientKissState.Solo solo = ClientKissState.solos.get(entity.getId());
        if (solo != null) {
            float ptS = Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(true);
            float aS = ClientKissState.soloAmount(solo, ptS);
            if (aS > 0.0F) {
                float tS = (float) ((ClientKissState.clientTicks - solo.start()) + ptS);
                self(solo, aS, tS, head, rightArm, leftArm, rightLeg, leftLeg);
                if (near(entity)) BodyFollow.inertia(entity.getId(), tS, 2.0F, head, rightArm, leftArm, rightLeg, leftLeg);
                if (near(entity)) BodyFollow.apply(entity, aS, tS, !entity.isSleeping() && !ClientKissState.lying.contains(entity.getId()), Mth.sin(tS * 0.16F), Mth.sin(tS * 0.09F),
                        head, body, rightArm, leftArm, rightLeg, leftLeg);
                hat.copyFrom(head);
            }
            return;
        }
        ClientKissState.KissPose pose = ClientKissState.poses.get(entity.getId());
        if (pose == null) return;
        float pt = Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(true);
        float a = ClientKissState.leanAmount(entity, pt);       // 0..1 — общий вход/выход
        if (a <= 0.0F) return;
        float t = (float) ((ClientKissState.clientTicks - pose.start()) + pt);

        KissTimeline.Timing tm = KissTimeline.timing(pose.variant(), pose.seed());
        float smooch = pulse(t, tm.shot1Start() + 8) + pulse(t, tm.switchAt() + 10);
        float breath = Mth.sin(t * 0.16F);
        float sway = Mth.sin(t * 0.09F);

        switch (pose.variant()) {
            case DIP -> dip(pose.leader(), a, t, smooch, breath, sway, head, rightArm, leftArm, rightLeg, leftLeg);
            case BED -> bed(entity, pose, a, t, smooch, breath, head, rightArm, leftArm, rightLeg, leftLeg);
            case PAT -> pat(pose.leader(), a, t, breath, sway, head, rightArm, leftArm, rightLeg, leftLeg);
            case FLOWER -> flower(pose.leader(), false, a, t, breath, sway, head, rightArm, leftArm, rightLeg, leftLeg);
            case FLOWER_KISS -> flower(pose.leader(), true, a, t, breath, sway, head, rightArm, leftArm, rightLeg, leftLeg);
            case GIVE -> give(pose.leader(), a, t, breath, sway, head, rightArm, leftArm, rightLeg, leftLeg);
            case SNOW -> snow(pose.leader(), snowPlanFor(entity, pose), pose.coverWho(), a, t, breath, head, rightArm, leftArm, rightLeg, leftLeg);
            case FOOD_JOY -> foodJoy(pose.leader(), a, t, breath, sway, head, rightArm, leftArm, rightLeg, leftLeg);
            case FOOD_BAD -> foodBad(pose.leader(), a, t, breath, sway, head, rightArm, leftArm, rightLeg, leftLeg);
            case FOOD_HAND -> foodHand(pose.leader(), a, t, breath, sway, head, rightArm, leftArm, rightLeg, leftLeg);
            case FOOD_FEED -> foodFeed(pose.leader(), a, t, breath, sway, head, rightArm, leftArm, rightLeg, leftLeg);
            default -> orbit(pose.seed(), pose.leader(), a, t, smooch, breath, sway, head, rightArm, leftArm, rightLeg, leftLeg);
        }
        if (near(entity)) BodyFollow.inertia(entity.getId(), t, 1.0F, head, rightArm, leftArm, rightLeg, leftLeg); // до эмоций
        emotions(pose.variant(), pose.seed(), pose.variant() == KissVariant.SNOW ? snowPlanFor(entity, pose) : null,
                pose.victimTurn(), pose.leader(), a, t, head, rightArm, leftArm, rightLeg, leftLeg);
        body.xRot = Mth.lerp(a, body.xRot, body.xRot + 0.03F * breath); // тело чуть «дышит»
        // живой слой: корпус тянется за руками и головой, конечности с инерцией.
        // DIP и BED — тело уже повёрнуто целиком, там только инерция и дыхание плеч
        boolean standing = pose.variant() != KissVariant.DIP && pose.variant() != KissVariant.BED && !entity.isSleeping()
                && !ClientKissState.lying.contains(entity.getId());
        if (near(entity)) BodyFollow.apply(entity, a, t, standing, breath, sway, head, body, rightArm, leftArm, rightLeg, leftLeg);
        hat.copyFrom(head);
    }

    // ---------- 1: стоя ----------
    // Позы зависят от seed сцены (одинаково у обоих игроков и у зрителей):
    //   ведущий: 0 — обнимает за талию, 1 — ладони на щеках, 2 — одна рука на талии, другая на затылке;
    //   принимающий: 0 — руки на плечах + ножка назад, 1 — обнимает за шею на носочках, 2 — ладони на груди, смущённо;
    //   голова склонена вправо или влево. Кто ведёт — решает сервер при старте (70% — тот, кто предложил).
    private static void orbit(int seed, boolean leader, float a, float t, float smooch, float breath, float sway,
                              ModelPart head, ModelPart rArm, ModelPart lArm, ModelPart rLeg, ModelPart lLeg) {
        float tilt = ((seed >> 4) & 1) == 0 ? 1.0F : -1.0F;
        rot(head, a, head.xRot + 0.12F + 0.10F * smooch, head.yRot + 0.07F * sway, head.zRot + 0.32F * tilt);
        orbitRole(seed, leader, a, t, breath, sway, rArm, lArm, rLeg, lLeg);
    }

    private static void orbitRole(int seed, boolean leader, float a, float t, float breath, float sway,
                                  ModelPart rArm, ModelPart lArm, ModelPart rLeg, ModelPart lLeg) {
        if (leader) {
            float hug = ease(t, KissTimeline.SHOT1_START - 2, 14) * a;
            switch (Math.floorMod(seed, 3)) {
                case 1 -> {   // ладони на щеках партнёра
                    rot(rArm, hug, -1.75F + 0.04F * breath, -0.38F, 0.05F);
                    rot(lArm, hug, -1.75F + 0.04F * breath, 0.38F, -0.05F);
                    rot(rLeg, a, -0.10F, 0.03F, 0.02F);
                    rot(lLeg, a, 0.10F, -0.03F, -0.02F);
                }
                case 2 -> {   // одна рука на талии, другая на затылке; шаг вперёд
                    rot(rArm, hug, -1.05F + 0.05F * breath, -0.62F, 0.10F);
                    rot(lArm, hug, -2.35F + 0.04F * breath, 0.62F, -0.05F);
                    rot(rLeg, a, 0.12F, 0.0F, 0.03F);
                    rot(lLeg, a, -0.22F, -0.05F, -0.03F);
                }
                default -> {  // обнимает за талию
                    rot(rArm, hug, -1.05F + 0.05F * breath, -0.62F, 0.10F);
                    rot(lArm, hug, -1.00F + 0.05F * breath, 0.62F, -0.10F);
                    rot(rLeg, a, -0.18F, 0.06F, 0.03F);
                    rot(lLeg, a, 0.14F, -0.08F, -0.04F);
                }
            }
        } else {
            float hold = ease(t, KissTimeline.SHOT1_START, 12) * a;
            float stroke = Mth.sin(t * 0.22F) * 0.08F;
            float pop = ease(t, KissTimeline.SHOT1_START + 6, 10) * a;
            switch (Math.floorMod(seed >> 2, 3)) {
                case 1 -> {   // обнимает за шею, на носочках
                    rot(rArm, hold, -2.45F + stroke, -0.80F, 0.10F);
                    rot(lArm, hold, -2.45F - stroke, 0.80F, -0.10F);
                    rot(rLeg, pop, 0.14F, 0.0F, 0.02F);
                    rot(lLeg, pop, 0.22F + 0.05F * sway, 0.0F, -0.02F);
                }
                case 2 -> {   // ладони на груди партнёра, коленки внутрь — смущённо
                    rot(rArm, hold, -1.00F + 0.04F * breath, -0.40F, 0.0F);
                    rot(lArm, hold, -0.95F + 0.04F * breath, 0.40F, 0.0F);
                    rot(rLeg, a, 0.0F, 0.18F, 0.04F);
                    rot(lLeg, pop, 0.12F + 0.05F * sway, -0.15F, -0.04F);
                }
                default -> {  // руки на плечи, нога назад — «на носочке»
                    rot(rArm, hold, -2.15F + stroke, -0.48F, 0.22F);
                    rot(lArm, hold, -2.10F - stroke, 0.48F, -0.22F);
                    rot(lLeg, pop, 0.85F + 0.06F * sway, 0.0F, -0.05F);
                    rot(rLeg, a, -0.06F, 0.0F, 0.02F);
                }
            }
        }
    }

    // ---------- 2: «поддержка» как в танце (по фото) ----------
    // Тело уже повёрнуто вокруг бёдер (ClientKissEvents.dipBody), поэтому углы ног/рук здесь — относительно
    // наклонённого тела: чтобы нога смотрела строго вниз, её надо повернуть обратно на угол наклона.
    private static void dip(boolean leader, float a, float t, float smooch, float breath, float sway,
                            ModelPart head, ModelPart rArm, ModelPart lArm, ModelPart rLeg, ModelPart lLeg) {
        float w1 = Mth.sin(t * 0.13F), w2 = Mth.sin(t * 0.13F + 1.7F), w3 = Mth.sin(t * 0.21F + 0.6F);
        if (leader) {
            float bend = (float) Math.toRadians(KissTimeline.DIP_LEADER_BEND);
            rot(head, a, 0.12F + 0.08F * smooch, head.yRot + 0.04F * sway, 0.15F);   // рот — к лицу партнёра
            float hold = ease(t, KissTimeline.SHOT1_START - 2, 12) * a;
            rot(rArm, hold, -bend - 0.25F + 0.04F * w1, -0.25F, 0.05F);              // под спиной
            rot(lArm, hold, -bend - 0.55F + 0.05F * w2, 0.40F, -0.10F);              // держит бедро / поднятую ногу
            // опорная нога — столбом вниз; вторая — далеко назад, противовес
            rot(rLeg, a, -bend - 0.05F + 0.03F * w1, 0.05F, 0.04F);
            rot(lLeg, a, 0.50F + 0.06F * w2, -0.05F, -0.12F);
        } else {
            float bend = (float) Math.toRadians(KissTimeline.DIP_RECEIVER_BEND);
            rot(head, a, 0.0F - 0.06F * smooch, head.yRot + 0.05F * sway, 0.15F);    // лицо прямо вверх, к ведущему
            float hold = ease(t, KissTimeline.SHOT1_START, 12) * a;
            rot(rArm, hold, -1.30F + 0.05F * w2, -0.30F, 0.10F);                     // вокруг шеи ведущего
            rot(lArm, hold, 1.65F + 0.18F * w3, 0.10F, -0.35F - 0.10F * w1);         // свисает к полу
            // одна нога стоит (вертикально), другая поднята вверх
            float lift = ease(t, KissTimeline.SHOT1_START + 4, 12) * a;
            rot(rLeg, a, bend - 0.45F + 0.05F * w1, 0.0F, 0.04F);   // чуть согнута к ведущему, не уходит в пол
            rot(lLeg, lift, -1.15F + 0.15F * w3, 0.08F, -0.06F);
        }
    }

    // ---------- поглаживание по голове ----------
    private static void pat(boolean leader, float a, float t, float breath, float sway,
                            ModelPart head, ModelPart rArm, ModelPart lArm, ModelPart rLeg, ModelPart lLeg) {
        float pat = Mth.sin(t * 0.6F);                                   // «хлоп-хлоп», период ≈ 0.5 с
        if (leader) {
            // правая рука поднята вперёд-вверх над макушкой и мягко похлопывает
            float raise = ease(t, KissTimeline.PAT.shot1Start() - 2, 10) * a;
            rot(rArm, raise, -2.05F + 0.16F * pat, -0.12F, 0.05F);
            rot(lArm, a, -0.15F + 0.04F * breath, 0.10F, -0.08F);       // вторая — спокойно
            rot(head, a, 0.30F, head.yRot + 0.05F * sway, 0.10F);         // смотрит на того, кого гладит
            rot(rLeg, a, -0.10F, 0.0F, 0.02F);
            rot(lLeg, a, 0.08F, 0.0F, -0.02F);
        } else {
            // голова чуть склонена и «подставлена», в такт руке; руки сложены перед собой
            rot(head, a, 0.32F + 0.05F * pat, head.yRot + 0.04F * sway, 0.18F);
            rot(rArm, a, -0.45F + 0.03F * breath, -0.45F, 0.05F);
            rot(lArm, a, -0.45F + 0.03F * breath, 0.45F, -0.05F);
            rot(rLeg, a, 0.0F, 0.12F, 0.02F);                            // чуть смущённо носки внутрь
            rot(lLeg, a, 0.0F, -0.12F, -0.02F);
        }
    }

    // ---------- цветок: дарящий спокоен, вся радость — у получателя ----------
    private static void flower(boolean leader, boolean kiss, float a, float t, float breath, float sway,
                               ModelPart head, ModelPart rArm, ModelPart lArm, ModelPart rLeg, ModelPart lLeg) {
        int give = KissTimeline.FLOWER.switchAt();
        int kissAt = KissTimeline.FLOWER_KISS_AT;
        float k = kiss ? ease(t, kissAt, 6) * (1.0F - ease(t, kissAt + 22, 8)) * a : 0.0F;
        if (leader) {
            // просто протягивает цветок и мягко наклоняет голову
            float reach = ease(t, KissTimeline.FLOWER.shot1Start(), 12) * (1.0F - ease(t, give + 4, 12)) * a;
            rot(rArm, reach, -1.30F + 0.02F * breath, -0.12F, 0.0F);
            rot(head, a, 0.08F, head.yRot + 0.03F * sway, 0.18F);
            rot(head, k, -0.05F, head.yRot + 0.35F, -0.25F);                  // подставляет щёку
            return;
        }
        // увидел — ладошки к щекам
        float cheeks = ease(t, KissTimeline.FLOWER.shot1Start() + 6, 6) * (1.0F - ease(t, give - 8, 4)) * a;
        rot(rArm, cheeks, -2.35F, -0.75F, 0.0F);
        rot(lArm, cheeks, -2.35F, 0.75F, 0.0F);
        rot(head, cheeks, -0.10F, head.yRot, 0.0F);
        // бережно берёт и нюхает
        float take = ease(t, give - 6, 5) * (1.0F - ease(t, give + 4, 4)) * a;
        rot(rArm, take, -1.25F, -0.10F, 0.0F);
        float sniff = ease(t, give + 4, 6) * (1.0F - ease(t, give + 22, 6)) * a;
        rot(rArm, sniff, -1.95F + 0.04F * breath, -0.55F, 0.0F);
        rot(head, sniff, 0.30F, head.yRot, 0.10F);
        // прижимает к груди двумя руками, голова набок, ножка назад
        float hug = ease(t, give + 22, 8) * a;
        rot(rArm, hug, -0.95F + 0.04F * breath, -0.60F, 0.0F);
        rot(lArm, hug, -0.95F + 0.04F * breath, 0.60F, 0.0F);
        rot(head, hug, 0.05F, head.yRot + 0.06F * sway, 0.30F);
        rot(lLeg, hug, 0.65F + 0.08F * sway, 0.0F, -0.05F);
        // поцелуй в щёку: одна рука с цветком у груди, другая — на плечо дарящему, голова набок
        rot(lArm, k, -1.90F, 0.45F, -0.10F);
        rot(head, k, 0.05F, head.yRot - 0.20F, 0.35F);
    }

    // ---------- предмет: из рук в руки ----------
    private static void give(boolean leader, float a, float t, float breath, float sway,
                             ModelPart head, ModelPart rArm, ModelPart lArm, ModelPart rLeg, ModelPart lLeg) {
        int at = KissTimeline.GIVE.switchAt();
        if (leader) {
            float hold = ease(t, KissTimeline.GIVE.shot1Start(), 10) * (1.0F - ease(t, at + 4, 10)) * a;
            rot(rArm, hold, -1.20F + 0.03F * breath, -0.25F, 0.0F);       // двумя руками перед собой
            rot(lArm, hold, -1.20F + 0.03F * breath, 0.25F, 0.0F);
            rot(head, a, 0.25F, head.yRot + 0.04F * sway, 0.0F);
        } else {
            float take = ease(t, at - 6, 6) * a;
            float keep = ease(t, at + 4, 10) * a;                           // прижимает к себе
            rot(rArm, take, -1.20F, -0.25F, 0.0F);
            rot(lArm, take, -1.20F, 0.25F, 0.0F);
            rot(rArm, keep, -0.80F + 0.03F * breath, -0.55F, 0.0F);
            rot(lArm, keep, -0.80F + 0.03F * breath, 0.55F, 0.0F);
            rot(head, a, 0.25F, head.yRot + 0.05F * sway, 0.0F);
        }
        rot(rLeg, a, -0.05F, 0.0F, 0.02F);
        rot(lLeg, a, 0.05F, 0.0F, -0.02F);
    }

    // ---------- снежок: перестрелка ----------
    private static void snow(boolean leader, int[][] plan, int coverWho, float a, float t, float breath,
                             ModelPart head, ModelPart rArm, ModelPart lArm, ModelPart rLeg, ModelPart lLeg) {
        int me = leader ? 0 : 1;
        // стойка «к бою»: руки чуть вперёд, пружинит на ногах
        float bounce = Mth.sin(t * 0.5F + me);
        rot(rArm, a, -0.55F + 0.05F * bounce, -0.15F, 0.12F);
        rot(lArm, a, -0.65F - 0.05F * bounce, 0.20F, -0.12F);
        rot(rLeg, a, 0.22F + 0.06F * bounce, 0.0F, 0.04F);
        rot(lLeg, a, -0.28F - 0.06F * bounce, 0.0F, -0.04F);

        if (coverWho == me && t > KissTimeline.RUN_START && t < KissTimeline.RUN_END) {
            // бег к укрытию: шаги реже и шире, руки в противоход
            float run = Mth.sin(t * 0.65F);
            rot(rLeg, a, 1.05F * run, 0.0F, 0.02F);
            rot(lLeg, a, -1.05F * run, 0.0F, -0.02F);
            rot(rArm, a, -0.85F * run - 0.2F, 0.0F, 0.12F);
            rot(lArm, a, 0.85F * run - 0.2F, 0.0F, -0.12F);
            head.xRot -= 0.10F * a;                                         // смотрит вперёд, куда бежит
            return;
        }
        // перезарядка: тянется к снегу, загребает и катает снежок в ладонях
        for (double[] sc : KissTimeline.snowScoops(plan, me)) {
            float s0 = (float) sc[0], s1 = (float) sc[1];
            float reach = ease(t, s0, 4) * (1.0F - ease(t, s1 - 4, 4)) * a;
            float pack = ease(t, (s0 + s1) / 2, 2) * reach;
            rot(rArm, reach, -0.95F + 0.25F * Mth.sin(t * 1.4F) * pack, -0.45F * pack, 0.0F);
            rot(lArm, reach, -0.95F - 0.25F * Mth.sin(t * 1.4F) * pack, 0.45F * pack, 0.0F);
            head.xRot += 0.35F * reach;
        }
        for (int[] th : plan) {
            int at = th[0];
            if (th[1] == me) {
                // мой бросок: левая рука «целится», правая — большой замах и бросок с проводкой
                float aim = ease(t, at - 10, 5) * (1.0F - ease(t, at + 4, 5)) * a;
                float windUp = ease(t, at - 10, 7) * (1.0F - ease(t, at - 1, 2)) * a;
                float thr = ease(t, at - 1, 2) * (1.0F - ease(t, at + 8, 6)) * a;
                rot(lArm, aim, -1.45F, 0.15F, 0.0F);
                rot(rArm, windUp, 0.95F, 0.10F, 0.25F);
                rot(rArm, thr, -1.95F, -0.20F, -0.10F);
                rot(rLeg, thr, -0.45F, 0.0F, 0.04F);                           // шаг вперёд на броске
            } else if (th[2] == 0) {
                // в меня попали: закрылся руками, отвернулся
                int hit = at + KissTimeline.SNOW_HIT_DELAY;
                float cover = ease(t, hit - 1, 3) * (1.0F - ease(t, hit + 8, 6)) * a;
                rot(rArm, cover, -2.10F, -0.45F, 0.10F);
                rot(lArm, cover, -2.10F, 0.45F, -0.10F);
                head.xRot += 0.25F * cover;
                head.yRot += 0.35F * cover;
            } else {
                // увернулся: пригнулся, руки над головой
                int hit = at + KissTimeline.SNOW_HIT_DELAY;
                float duck = ease(t, hit - 4, 3) * (1.0F - ease(t, hit + 5, 5)) * a;
                rot(rArm, duck, -2.70F, -0.30F, 0.20F);
                rot(lArm, duck, -2.70F, 0.30F, -0.20F);
                head.xRot += 0.45F * duck;
            }
        }
    }

    // ---------- еда, сцена 1: «радость» ----------
    private static void foodJoy(boolean leader, float a, float t, float breath, float sway,
                                ModelPart head, ModelPart rArm, ModelPart lArm, ModelPart rLeg, ModelPart lLeg) {
        int grab = KissTimeline.FOOD_JOY.switchAt(), in = KissTimeline.JOY_STEP_IN, back = KissTimeline.JOY_STEP_BACK_END;
        int spinEnd = KissTimeline.JOY_SPIN_END, kiss = KissTimeline.JOY_KISS;
        if (leader) {
            float offer = ease(t, KissTimeline.FOOD_JOY.shot1Start(), 10) * (1.0F - ease(t, grab + 2, 10)) * a;
            rot(rArm, offer, -1.30F + 0.03F * breath, -0.12F, 0.0F);         // протягивает еду
            float open = ease(t, kiss - 6, 8) * a;                              // раскрывает руки навстречу
            rot(rArm, open, -0.70F, -0.45F, 0.0F);
            rot(lArm, open, -0.70F, 0.45F, 0.0F);
            rot(head, a, 0.15F, head.yRot + 0.05F * sway, 0.20F * open);
            rot(rLeg, a, -0.05F, 0.0F, 0.02F);
            rot(lLeg, a, 0.05F, 0.0F, -0.02F);
            return;
        }
        // удивился: голова назад, руки к груди
        float surprise = ease(t, KissTimeline.JOY_SURPRISE, 4) * (1.0F - ease(t, in, 6)) * a;
        rot(head, surprise, -0.30F, 0.0F, 0.0F);
        rot(rArm, surprise, -0.95F, -0.30F, 0.55F);
        rot(lArm, surprise, -0.95F, 0.30F, -0.55F);
        // тянется и хватает
        float reach = ease(t, grab - 8, 6) * (1.0F - ease(t, grab + 4, 6)) * a;
        rot(rArm, reach, -1.40F, -0.10F, 0.0F);
        // радость: еда над головой двумя руками, ноги по очереди высоко — «выскакивают из таза»
        float joy = ease(t, back, 4) * (1.0F - ease(t, spinEnd - 2, 6)) * a;
        float wiggle = Mth.sin(t * 1.3F);
        rot(rArm, joy, -2.95F + 0.10F * wiggle, -0.15F, 0.10F);
        rot(lArm, joy, -2.95F - 0.10F * wiggle, 0.15F, -0.10F);
        rot(rLeg, joy, -1.15F * Math.max(0.0F, wiggle), 0.0F, 0.12F * wiggle);
        rot(lLeg, joy, -1.15F * Math.max(0.0F, -wiggle), 0.0F, 0.12F * wiggle);
        rot(head, joy, -0.25F, 0.0F, 0.15F * wiggle);
        // поцелуй в щёку: руки на плечи, голова набок
        float k = ease(t, kiss, 8) * a;
        rot(rArm, k, -2.05F + 0.03F * breath, -0.50F, 0.15F);
        rot(lArm, k, -2.00F + 0.03F * breath, 0.50F, -0.15F);
        rot(head, k, 0.10F, head.yRot + 0.04F * sway, 0.32F);
    }

    // ---------- еда, сцена 2: скромно взял и поцеловал → сидят, второй ест ----------
    private static void foodFeed(boolean leader, float a, float t, float breath, float sway,
                                 ModelPart head, ModelPart rArm, ModelPart lArm, ModelPart rLeg, ModelPart lLeg) {
        int take = KissTimeline.FOOD_FEED.switchAt(), kiss = KissTimeline.FEED_KISS;
        if (t < KissTimeline.FEED_CUT) {
            if (leader) {
                float offer = ease(t, KissTimeline.FOOD_FEED.shot1Start(), 10) * (1.0F - ease(t, take + 2, 8)) * a;
                rot(rArm, offer, -1.30F + 0.03F * breath, -0.12F, 0.0F);     // протягивает еду
                rot(head, a, 0.15F, head.yRot + 0.04F * sway, 0.18F * ease(t, kiss - 2, 6));
                rot(rLeg, a, -0.05F, 0.0F, 0.02F);
                rot(lLeg, a, 0.05F, 0.0F, -0.02F);
            } else {
                // скромно: голова опущена, руки сложены, маленькие шажки
                float shy = (1.0F - ease(t, kiss - 4, 6)) * a;
                rot(head, shy, 0.38F, head.yRot + 0.04F * sway, 0.10F);
                rot(rArm, shy, -0.50F, -0.50F, 0.0F);
                rot(lArm, shy, -0.50F, 0.50F, 0.0F);
                float reach = ease(t, take - 6, 5) * (1.0F - ease(t, take + 3, 5)) * a;
                rot(rArm, reach, -1.30F, -0.10F, 0.0F);                       // берёт
                float k = ease(t, kiss - 4, 5) * (1.0F - ease(t, kiss + 8, 5)) * a;
                rot(head, k, 0.05F, head.yRot, 0.35F);                         // поцелуй в щёку
                rot(rArm, k, -1.20F, -0.40F, 0.0F);                            // ладони на груди первого
                rot(lArm, k, -1.20F, 0.40F, 0.0F);
            }
            return;
        }
        // ---- сидят на земле ----
        float bites = 0.0F;
        for (int b : KissTimeline.FEED_BITES) bites += pulse(t, b);
        float chew = Mth.sin(t * 1.6F) * 0.04F;
        if (leader) {
            // сзади: ноги вперёд и широко, обнимает за талию, голова на плече второго
            rot(rLeg, a, -1.45F, 0.50F, 0.0F);
            rot(lLeg, a, -1.45F, -0.50F, 0.0F);
            rot(rArm, a, -1.15F + 0.03F * breath, -0.55F, 0.0F);
            rot(lArm, a, -1.10F + 0.03F * breath, 0.55F, 0.0F);
            rot(head, a, 0.30F, head.yRot + 0.04F * sway, 0.28F);
        } else {
            // между ног первого, ест: правая рука ко рту, кивки на каждом укусе
            rot(rLeg, a, -1.45F, 0.15F, 0.0F);
            rot(lLeg, a, -1.45F, -0.15F, 0.0F);
            rot(rArm, a, -1.95F + 0.15F * bites, -0.45F, 0.0F);
            rot(lArm, a, -0.65F + 0.02F * breath, 0.30F, 0.0F);              // лежит на руке первого
            rot(head, a, 0.12F + 0.20F * bites + chew, head.yRot + 0.04F * sway, -0.08F);
        }
    }

    // ---------- еда с вредным эффектом: «Фу!» ----------
    private static void foodBad(boolean leader, float a, float t, float breath, float sway,
                                ModelPart head, ModelPart rArm, ModelPart lArm, ModelPart rLeg, ModelPart lLeg) {
        int take = KissTimeline.FOOD_BAD.switchAt(), sniffT = KissTimeline.BAD_SNIFF, yuckT = KissTimeline.BAD_GRIMACE;
        int throwT = KissTimeline.BAD_THROW, turnT = KissTimeline.BAD_TURN;
        if (leader) {
            float offer = ease(t, KissTimeline.FOOD_BAD.shot1Start(), 10) * (1.0F - ease(t, take + 2, 8)) * a;
            rot(rArm, offer, -1.30F + 0.03F * breath, -0.12F, 0.0F);
            // «ну пожалуйста, прости»: ладони сложены у груди, голова виновато вниз, переминается
            float plead = ease(t, turnT + 2, 8) * (1.0F - ease(t, turnT + 56, 8)) * a;
            rot(rArm, plead, -1.25F, -0.60F, 0.0F);
            rot(lArm, plead, -1.25F, 0.60F, 0.0F);
            rot(head, plead, 0.40F, head.yRot + 0.05F * sway, 0.12F);
            float shuffle = Mth.sin(t * 0.7F) * 0.12F * plead;
            rLeg.xRot += shuffle;
            lLeg.xRot -= shuffle;
            // потом осторожно тянется к плечу
            float reach = ease(t, turnT + 56, 10) * a;
            rot(rArm, reach, -1.45F, -0.10F, 0.05F);
            rot(lArm, reach, -0.30F, 0.10F, -0.05F);
            rot(head, reach, 0.25F, head.yRot, 0.20F);
            return;
        }
        // берёт
        float takeA = ease(t, take - 6, 5) * (1.0F - ease(t, take + 4, 5)) * a;
        rot(rArm, takeA, -1.30F, -0.10F, 0.0F);
        // нюхает: подносит к лицу, морщит нос
        float sniff = ease(t, take + 4, 6) * (1.0F - ease(t, yuckT + 1, 2)) * a;
        rot(rArm, sniff, -1.95F, -0.50F, 0.0F);
        rot(head, sniff, 0.22F + 0.05F * Mth.sin(t * 2.2F), head.yRot, 0.0F);
        // фу: рука с едой — на вытянутой в сторону, второй рукой зажал нос, отступил, колени подогнулись,
        // голова мотает «нет-нет»
        float yuck = ease(t, yuckT, 2) * (1.0F - ease(t, throwT - 6, 3)) * a;
        rot(rArm, yuck, -1.35F, 0.55F, 0.75F);
        rot(lArm, yuck, -2.40F, 0.65F, 0.0F);
        rot(head, yuck, -0.30F, head.yRot + 0.30F * Mth.sin(t * 1.5F), 0.15F);
        rot(rLeg, yuck, 0.45F, 0.0F, 0.10F);                                 // нога назад
        rot(lLeg, yuck, -0.30F, 0.0F, -0.08F);
        // бросок: большой замах над головой — и через плечо
        float wind = ease(t, throwT - 6, 4) * (1.0F - ease(t, throwT, 2)) * a;
        float fling = ease(t, throwT, 2) * (1.0F - ease(t, turnT, 4)) * a;
        rot(rArm, wind, -2.70F, 0.20F, 0.30F);
        rot(rArm, fling, -1.20F, -0.30F, -0.20F);
        rot(lArm, wind + fling, -0.40F, 0.0F, -0.30F);
        // обида: туго скрещённые руки, подбородок вверх, отвернулся, нетерпеливо стучит ногой
        float sulk = ease(t, turnT, 6) * a;
        rot(rArm, sulk, -1.15F, -1.00F, 0.0F);
        rot(lArm, sulk, -1.05F, 1.00F, 0.0F);
        rot(head, sulk, -0.25F, head.yRot + 0.40F, -0.10F);
        rot(rLeg, sulk, 0.0F, 0.0F, 0.06F);
        float tap = Math.max(0.0F, Mth.sin(t * 0.9F)) * ease(t, turnT + 10, 6);     // топ-топ
        rot(lLeg, sulk, -0.35F * tap, 0.0F, -0.06F);
        rLeg.xRot -= 0.50F * spike(t, turnT + 4, 2.0F) * a;                  // первое «топ!»
    }

    // ---------- еда, сцена 3: «покормить с рук» ----------
    // Первый держит еду у рта второго; тот откусывает, забирает остаток, прижимает к себе, жуёт и радуется.
    private static void foodHand(boolean leader, float a, float t, float breath, float sway,
                                 ModelPart head, ModelPart rArm, ModelPart lArm, ModelPart rLeg, ModelPart lLeg) {
        int take = KissTimeline.FOOD_HAND.switchAt();
        if (leader) {
            float hold = ease(t, KissTimeline.FOOD_HAND.shot1Start(), 10) * (1.0F - ease(t, take, 8)) * a;
            rot(rArm, hold, -1.55F + 0.03F * breath, -0.12F, 0.0F);       // держит у рта второго
            float smile = ease(t, take + 4, 10) * a;                        // потом просто смотрит и улыбается
            rot(head, a, 0.12F, head.yRot + 0.03F * sway, 0.22F * smile);
            return;
        }
        float bites = pulse(t, 34) + pulse(t, 44) + pulse(t, 54) + pulse(t, 74) + pulse(t, 100);
        float chew = Mth.sin(t * 1.6F) * 0.05F * (ease(t, 34, 4) * (1.0F - ease(t, 126, 6)));
        rot(head, a, 0.15F + 0.25F * bites + chew, head.yRot + 0.04F * sway, 0.12F);
        // забрал остаток и прижимает к себе, ещё откусывает
        float keep = ease(t, take, 6) * a;
        rot(rArm, keep, -1.10F - 0.6F * (pulse(t, 74) + pulse(t, 100)) + 0.03F * breath, -0.50F, 0.0F);
        rot(lArm, keep, -0.90F + 0.03F * breath, 0.55F, 0.0F);
        // «спасибо!»: кивок и пританцовывает
        float thanks = ease(t, 116, 6) * a;
        head.xRot += 0.25F * pulse(t, 120) * a;
        float swing = Mth.sin(t * 0.55F);
        rot(rLeg, a, -0.05F + 0.20F * thanks * swing, 0.0F, 0.02F);
        rot(lLeg, a, 0.05F - 0.20F * thanks * swing, 0.0F, -0.02F);
    }

    // ---------- «на себя»: ест или пьёт → отрыжка → смущение ----------
    private static void self(ClientKissState.Solo so, float a, float t, ModelPart head,
                             ModelPart rArm, ModelPart lArm, ModelPart rLeg, ModelPart lLeg) {
        KissTimeline.SelfPlan plan = KissTimeline.selfPlan(so.seed());
        int consume = plan.consume(), burp = plan.burp();
        boolean drink = so.kind() == KissVariant.SELF_DRINK;
        float breath = Mth.sin(t * 0.16F);
        float bites = 0.0F;
        for (int b : plan.bites()) bites += pulse(t, b);
        float use = ease(t, 12, 6) * (1.0F - ease(t, consume, 6)) * a;
        if (drink) {
            // пьёт: бутылка ко рту, голова запрокинута, глотки
            rot(rArm, use, -2.35F, -0.30F, 0.0F);
            rot(head, use, -0.45F + 0.10F * bites, head.yRot, 0.0F);
            rot(lArm, use, -0.25F, 0.10F, -0.15F);
            // вытирает рот рукавом
            float wipe = ease(t, consume + 2, 3) * (1.0F - ease(t, consume + 12, 3)) * a;
            rot(lArm, wipe, -1.80F, -0.6F + 1.2F * ease(t, consume + 3, 8), 0.0F);
        } else {
            // ест: двумя руками у рта, кусает и жуёт
            rot(rArm, use, -1.85F + 0.03F * breath, -0.45F, 0.0F);
            rot(lArm, use, -1.70F + 0.03F * breath, 0.45F, 0.0F);
            float chew = Mth.sin(t * 1.6F) * 0.05F;
            rot(head, use, 0.18F + 0.22F * bites + chew, head.yRot, 0.0F);
        }
        // отрыжка: резко голова назад, плечи вверх
        float b = spike(t, burp, 2.5F) * a;
        head.xRot -= 0.45F * b;
        rArm.zRot += 0.25F * b;
        lArm.zRot -= 0.25F * b;
        // смущение: ладони на рот, оглядывается; потом голова вниз, носки внутрь, поклон
        float cover = ease(t, burp + 3, 3) * (1.0F - ease(t, burp + 32, 6)) * a;
        rot(rArm, cover, -2.15F, -0.60F, 0.0F);
        rot(lArm, cover, -2.10F, 0.60F, 0.0F);
        rot(head, cover, 0.10F, 0.50F * Mth.sin(t * 0.25F), 0.0F);
        float shy = ease(t, burp + 30, 8) * a;
        rot(head, shy, 0.38F, 0.08F * Mth.sin(t * 0.2F), 0.18F);
        rot(rArm, shy, -0.50F, -0.50F, 0.0F);
        rot(lArm, shy, -0.50F, 0.50F, 0.0F);
        rot(rLeg, shy, 0.0F, 0.15F, 0.02F);
        rot(lLeg, shy, 0.0F, -0.15F, -0.02F);
        // мелкая дрожь от неловкости
        rArm.zRot += jit(t, 0.04F) * shy;
        lArm.zRot -= jit(t + 1, 0.04F) * shy;
    }

    // ---------- 3: на кровати (по фото) ----------
    // Модель лежит на спине головой к изголовью. Справа у неё в мире вектор (D.z, 0, -D.x), где D — куда смотрит
    // кровать. Отсюда узнаём, с какой стороны партнёр, и выбираем «ближние» и «дальние» руку и ногу.
    // Знаки: правая рука наружу zRot > 0, левая наружу zRot < 0; к центру — правая yRot < 0, левая yRot > 0;
    // голова вправо — yRot > 0.
    private static void bed(LivingEntity self, ClientKissState.KissPose pose, float a, float t, float smooch, float breath,
                            ModelPart head, ModelPart rArm, ModelPart lArm, ModelPart rLeg, ModelPart lLeg) {
        if (KissTimeline.bedScene(pose.seed()) == 1) {
            straddle(pose, a, t, smooch, breath, head, rArm, lArm, rLeg, lLeg);
            return;
        }
        boolean partnerRight = partnerOnRight(self, pose);
        float s = partnerRight ? 1.0F : -1.0F;                  // +1: партнёр справа
        ModelPart nearArm = partnerRight ? rArm : lArm, farArm = partnerRight ? lArm : rArm;
        ModelPart nearLeg = partnerRight ? rLeg : lLeg, farLeg = partnerRight ? lLeg : rLeg;
        float hug = ease(t, KissTimeline.SHOT1_START, 14) * a;
        // «случайные» ноги — у каждого поцелуя свои, но одинаковые у всех игроков
        float r = ((pose.start() * 37 + self.getId() * 11) & 7) / 7.0F;

        if (!pose.onTop()) {
            // нижний: на спине, голова к партнёру, ближняя рука откинута (на ней лежит верхний),
            // дальняя тянется через тело к талии верхнего; одна нога в сторону
            rot(head, a, 0.05F * smooch, s * 0.55F, s * 0.10F);
            rot(nearArm, a, -0.15F, 0.0F, s * 1.35F);                     // откинута в сторону партнёра
            rot(farArm, hug, -1.05F + 0.04F * breath, s * -0.85F, 0.0F);  // через себя к талии верхнего
            rot(nearLeg, a, -0.05F, 0.0F, s * -0.08F);                    // чуть внутрь
            rot(farLeg, a, -0.15F * r, 0.0F, s * -(0.30F + 0.15F * r));   // в сторону
        } else {
            // верхний: на боку, лицом вниз к лицу нижнего
            rot(head, a, 0.20F + 0.08F * smooch, s * 0.20F, 0.0F);
            rot(nearArm, a, -0.20F, 0.0F, s * 1.45F);                     // горизонтально под нижнего, в кровать
            rot(farArm, hug, -1.35F + 0.04F * breath, s * -0.75F, 0.0F);  // обнимает к дальнему боку
            // ноги для равновесия: одна вперёд, другая назад
            rot(nearLeg, a, -0.45F - 0.25F * r, 0.0F, s * 0.10F);
            rot(farLeg, a, 0.20F + 0.20F * (1.0F - r), 0.0F, s * -0.12F);
        }
    }

    /** «Сверху»: 0 — сидит и смотрит, 1 — наклонился к лицу и целует. */
    public static float straddleLean(float t) {
        return ease(t, KissTimeline.STRADDLE_LEAN_AT, KissTimeline.STRADDLE_LEAN_LEN);
    }

    /** Насколько сидящий «сверху» наклонён вперёд (градусы) — то же значение использует поворот всей модели. */
    public static float straddleBendDeg(float t) {
        return Mth.lerp(straddleLean(t), 12.0F, 80.0F);
    }

    // ---------- 3б: на кровати «сверху» ----------
    // Нижний лежит на спине посередине кровати: руки раскинуты (почти случайно) или держат верхнего за талию.
    // Верхний сидит верхом над его бёдрами, ноги по бокам; сначала упирается руками ему в грудь и смотрит,
    // потом опускается к лицу, переставив руки шире (упирается в кровать у плеч), и целует.
    // Наклон всей модели верхнего делает ClientKissEvents (вокруг бёдер) — тут углы рук/ног относительно
    // наклонённого тела: чтобы рука смотрела вниз, её поворачиваем вперёд на угол наклона.
    private static void straddle(ClientKissState.KissPose pose, float a, float t, float smooch, float breath,
                                 ModelPart head, ModelPart rArm, ModelPart lArm, ModelPart rLeg, ModelPart lLeg) {
        float lean = straddleLean(t);
        int seed = pose.seed();
        if (!pose.onTop()) {
            float hold = ease(t, KissTimeline.SHOT1_START, 14) * a;
            rot(head, a, -0.10F - 0.10F * lean + 0.05F * smooch, 0.0F, 0.0F);       // смотрит на верхнего
            if (((seed >>> 9) & 1) == 0) {                                         // держит за талию
                rot(rArm, hold, -1.35F + 0.04F * breath, -0.35F, 0.0F);
                rot(lArm, hold, -1.35F + 0.04F * breath, 0.35F, 0.0F);
            } else {                                                               // раскинул руки
                float rr = ((seed >>> 10) & 7) / 7.0F, rl = ((seed >>> 13) & 7) / 7.0F;
                rot(rArm, a, -0.25F * rr, 0.0F, 0.85F + 0.65F * rr);
                rot(lArm, a, -0.25F * rl, 0.0F, -(0.85F + 0.65F * rl));
            }
            float ll = ((seed >>> 16) & 3) / 3.0F;
            rot(rLeg, a, -0.05F * ll, 0.0F, 0.10F + 0.08F * ll);
            rot(lLeg, a, 0.0F, 0.0F, -0.10F - 0.08F * (1.0F - ll));
        } else {
            float bend = (float) Math.toRadians(straddleBendDeg(t));
            float sit = a * (1.0F - lean), down = a * lean;
            // сидит: ладони на груди нижнего
            rot(rArm, sit, -0.95F + 0.03F * breath, -0.15F, 0.08F);
            rot(lArm, sit, -0.95F + 0.03F * breath, 0.15F, -0.08F);
            // опустился: руки шире, упирается в кровать у его плеч (в мире — прямо вниз)
            rot(rArm, down, -bend + 0.05F + 0.03F * breath, 0.0F, 0.55F);
            rot(lArm, down, -bend + 0.05F + 0.03F * breath, 0.0F, -0.55F);
            rot(head, a, Mth.lerp(lean, 0.55F, 0.05F) + 0.06F * smooch, 0.0F, 0.25F * lean);
            // на коленях верхом: ноги назад-вниз и в стороны (в мире), с поправкой на наклон тела
            rot(rLeg, a, 0.95F - bend, 0.0F, 0.45F);
            rot(lLeg, a, 0.95F - bend, 0.0F, -0.45F);
        }
    }

    private static boolean partnerOnRight(LivingEntity self, ClientKissState.KissPose pose) {
        net.minecraft.core.Direction d = self.getBedOrientation();
        net.minecraft.world.entity.Entity partner = self.level().getEntity(pose.partnerId());
        if (d == null || partner == null) return pose.leader();
        double rx = d.getStepZ(), rz = -d.getStepX();
        return (partner.getX() - self.getX()) * rx + (partner.getZ() - self.getZ()) * rz > 0;
    }

    // ================= эмоциональный слой =================
    // Поверх основной позы — мелкие добавки: дрожь, вздрагивания, скованность, суета руками, пинки ногами.

    /** Быстрая нервная дрожь (неровная, не синус). */
    private static float jit(float t, float amp) {
        return amp * Mth.sin(t * 2.9F) * Mth.sin(t * 1.7F + 0.5F);
    }

    /** Резкий короткий всплеск около тика at (вздрогнул). */
    private static float spike(float t, float at, float width) {
        float d = (t - at) / width;
        return (float) Math.exp(-d * d);
    }

    /** Затухающий «хвост» после тика at. */
    private static float after(float t, float at, float decay) {
        return t < at ? 0.0F : (float) Math.exp(-(t - at) / decay);
    }

    /** Медленная неровная суета (переминается, перебирает руками). */
    private static float fidget(float t) {
        return Mth.sin(t * 0.37F) + 0.5F * Mth.sin(t * 0.61F + 1.3F);
    }

    private static void emotions(KissVariant v, int seed, int[][] snowPlan, float victimTurn, boolean leader, float a, float t, ModelPart head,
                                 ModelPart rArm, ModelPart lArm, ModelPart rLeg, ModelPart lLeg) {
        KissTimeline.Timing tm = KissTimeline.timing(v, seed);
        int s1 = tm.shot1Start() + 8, s2 = tm.switchAt() + 10; // моменты «чмоков» у поцелуев
        switch (v) {
            case ORBIT -> {
                if (leader) {
                    float tense = ease(t, tm.shot1Start(), 4) * (1.0F - ease(t, s1, 3));   // замер перед поцелуем
                    float squeeze = after(t, s1, 8) + after(t, s2, 8);                     // радостно стиснул
                    rArm.yRot -= (0.08F * tense + 0.10F * squeeze) * a;
                    lArm.yRot += (0.08F * tense + 0.10F * squeeze) * a;
                    head.xRot += 0.05F * tense * a;
                } else {
                    float shiver = after(t, s1, 10) + after(t, s2, 10);
                    rArm.zRot += (0.04F * fidget(t) + jit(t, 0.06F) * shiver) * a;
                    lArm.zRot -= (0.04F * fidget(t + 3) + jit(t + 1, 0.06F) * shiver) * a;
                    head.zRot += jit(t, 0.05F) * shiver * a;
                    lLeg.xRot += 0.30F * Math.max(0.0F, Mth.sin((t - s1) * 0.6F)) * after(t, s1, 14) * a;  // пинок ножкой
                }
            }
            case DIP -> {
                if (leader) {
                    rLeg.xRot += jit(t, 0.025F) * a;                                     // опорная нога дрожит
                    rArm.xRot += jit(t + 2, 0.02F) * a;
                } else {
                    lArm.zRot += 0.15F * Mth.sin(t * 0.35F) * a;                        // рука болтается
                    lLeg.xRot += (0.12F * Mth.sin(t * 0.45F) - 0.18F * (spike(t, s1, 2) + spike(t, s2, 2))) * a;
                }
            }
            case BED -> {
                head.yRot += 0.05F * Mth.sin(t * 0.2F) * a;                             // трётся головой
                rLeg.zRot += 0.05F * Mth.sin(t * 0.9F) * a;                             // шевелит ступнями
                lLeg.zRot -= 0.05F * Mth.sin(t * 0.9F + 1.0F) * a;
                if (leader) { rArm.xRot += 0.06F * Mth.sin(t * 0.3F) * a; lArm.xRot += 0.06F * Mth.sin(t * 0.3F + 1.5F) * a; }
            }
            case PAT -> {
                float pat = Math.max(0.0F, Mth.sin(t * 0.6F));
                if (leader) {
                    lArm.zRot -= 0.05F * fidget(t) * a;                                 // свободная рука суетится
                } else {
                    rArm.zRot -= 0.12F * pat * a;                                       // втягивает плечи
                    lArm.zRot += 0.12F * pat * a;
                    head.xRot -= 0.06F * pat * a;                                       // подставляет макушку
                    rLeg.xRot += 0.08F * Mth.sin(t * 0.8F) * a;                         // пружинит
                    lLeg.xRot -= 0.08F * Mth.sin(t * 0.8F) * a;
                }
            }
            case FLOWER, FLOWER_KISS -> {
                if (!leader) {
                    int give = tm.switchAt();
                    float jolt = spike(t, give, 2.0F);
                    head.xRot -= 0.20F * jolt * a;                                      // вздрогнул от радости
                    float happy = ease(t, give + 22, 8);
                    head.zRot += 0.08F * Mth.sin(t * 0.3F) * happy * a;                 // покачивает головой
                    rArm.zRot += jit(t, 0.03F) * after(t, give, 14) * a;                // трепещет
                }
            }
            case GIVE -> {
                int at = tm.switchAt();
                if (leader) {
                    head.xRot += 0.12F * spike(t, at, 3) * a;                           // кивает
                } else {
                    float excited = after(t, at + 2, 12);
                    rArm.zRot += jit(t, 0.08F) * excited * a;                           // трясётся от радости
                    lArm.zRot -= jit(t + 1, 0.08F) * excited * a;
                    head.zRot += jit(t + 2, 0.06F) * excited * a;
                }
            }
            case SNOW -> {
                int me = leader ? 0 : 1;
                if (me == 1) {
                    int kind = KissTimeline.facingKind(victimTurn);
                    int first = KissTimeline.FIRST_HIT;
                    if (kind == 0) {
                        // видит, что в него целятся: заранее прикрывается
                        float guard = ease(t, first - 12, 6) * (1.0F - ease(t, first + 2, 4)) * a;
                        rot(rArm, guard, -1.6F, -0.4F, 0.1F);
                        rot(lArm, guard, -1.6F, 0.4F, -0.1F);
                    } else if (kind == 1) {
                        head.yRot += 0.6F * spike(t, first + 1, 2.5F) * Math.signum(victimTurn) * a; // голова — в сторону броска
                    } else {
                        float shock = spike(t, first + 1, 2.0F);                              // в шоке: руки вверх
                        rArm.xRot -= 1.2F * shock * a;
                        lArm.xRot -= 1.2F * shock * a;
                        rArm.zRot += 0.5F * shock * a;
                        lArm.zRot -= 0.5F * shock * a;
                        float tremble = after(t, first + 4, 14);                             // и ещё трясётся
                        head.zRot += jit(t, 0.08F) * tremble * a;
                    }
                }
                for (int[] th : snowPlan) {
                    int hit = th[0] + KissTimeline.SNOW_HIT_DELAY;
                    boolean myThrowHit = th[1] == me && th[2] == 0, iDodged = th[1] != me && th[2] == 1;
                    if (th[1] == me && th[2] == 1) {
                        head.yRot += 0.25F * Mth.sin(t * 1.4F) * after(t, hit, 10) * a;  // промазал — досадливо мотает головой
                    } else if (myThrowHit || iDodged) {
                        float giggle = after(t, hit, 10);
                        head.xRot += 0.08F * Mth.sin(t * 2.2F) * giggle * a;            // хихикает
                        lArm.xRot += 0.06F * Mth.sin(t * 2.2F + 1.0F) * giggle * a;
                    } else {
                        float cold = after(t, hit, 12);
                        rArm.zRot += jit(t, 0.09F) * cold * a;                          // ёжится
                        lArm.zRot -= jit(t + 1, 0.09F) * cold * a;
                        rLeg.zRot += jit(t + 2, 0.04F) * cold * a;
                    }
                }
            }
            case FOOD_JOY -> {
                if (leader) {
                    head.xRot -= 0.12F * spike(t, tm.switchAt(), 2) * a;                // отшатнулся — выхватили
                } else {
                    float jolt = spike(t, KissTimeline.JOY_SURPRISE, 1.5F);              // резко вздрогнул
                    rArm.xRot -= 0.30F * jolt * a;
                    lArm.xRot -= 0.30F * jolt * a;
                    head.xRot -= 0.20F * jolt * a;
                    float approach = ease(t, KissTimeline.JOY_STEP_IN, 3) * (1.0F - ease(t, tm.switchAt() - 6, 3));
                    rArm.zRot += 0.05F * fidget(t) * approach * a;                      // суетится, пока решается взять
                }
            }
            case FOOD_FEED -> {
                if (t < KissTimeline.FEED_CUT) {
                    if (!leader) {
                        float shy = 1.0F - ease(t, KissTimeline.FEED_KISS - 4, 6);
                        rArm.yRot += 0.06F * Mth.sin(t * 1.1F) * shy * a;               // трёт ладони
                        lArm.yRot -= 0.06F * Mth.sin(t * 1.1F) * shy * a;
                        head.yRot += 0.20F * Mth.sin(t * 0.25F) * shy * a;              // стреляет глазами
                        float frozen = ease(t, KissTimeline.FEED_KISS + 8, 3) * (1.0F - ease(t, KissTimeline.FEED_SPIN, 4));
                        rArm.yRot -= 0.15F * frozen * a;                                // смутился — сжался
                        lArm.yRot += 0.15F * frozen * a;
                        head.xRot += 0.15F * frozen * a;
                    }
                } else if (leader) {
                    head.zRot += 0.05F * Mth.sin(t * 0.2F) * a;                         // тихо покачивается
                } else {
                    rLeg.xRot += 0.15F * Mth.sin(t * 0.5F) * a;                         // болтает ногами
                    lLeg.xRot -= 0.15F * Mth.sin(t * 0.5F) * a;
                }
            }
            case FOOD_BAD -> {
                if (leader) {
                    lArm.zRot -= 0.05F * fidget(t) * ease(t, KissTimeline.BAD_TURN, 6) * a;  // мнётся виновато
                } else {
                    float irritated = ease(t, KissTimeline.BAD_TURN, 6);
                    float hmph = spike(t, KissTimeline.BAD_TURN + 30, 2.0F) + spike(t, KissTimeline.BAD_TURN + 62, 2.0F);
                    head.yRot += 0.35F * hmph * a;                                          // «хмпф!» — дёрнул головой
                    head.xRot -= 0.15F * hmph * a;
                    rArm.zRot += jit(t, 0.05F) * irritated * a;                             // раздражённо подёргивает плечами
                    lArm.zRot -= jit(t + 1, 0.05F) * irritated * a;
                    head.xRot -= 0.10F * spike(t, KissTimeline.BAD_GRIMACE, 1.5F) * a;      // передёрнуло
                }
            }
            case FOOD_HAND -> {
                float chew = !leader && t > 34 && t < 126 ? 1.0F : 0.0F;           // жуёт только второй
                rArm.zRot += 0.04F * Mth.sin(t * 1.6F) * chew * a;                      // плечи ходят, пока жуёт
                lArm.zRot -= 0.04F * Mth.sin(t * 1.6F) * chew * a;
            }
            default -> { }
        }
    }

    private static int[][] snowPlanFor(LivingEntity self, ClientKissState.KissPose pose) {
        net.minecraft.world.entity.Entity partner = self.level().getEntity(pose.partnerId());
        if (partner == null) return KissTimeline.snowThrows(pose.seed(), pose.coverWho());
        return ClientKissEvents.snowPlan(pose, self, partner);
    }

    /** Плавно переводит часть модели к целевым углам с силой k (0..1). */
    /** «Живой» слой считаем только для тех, кто ближе 40 блоков: дальше мелких движений всё равно не видно. */
    private static boolean near(LivingEntity e) {
        return Minecraft.getInstance().gameRenderer.getMainCamera().getPosition().distanceToSqr(e.position()) < 40 * 40;
    }

    private static void rot(ModelPart p, float k, float x, float y, float z) {
        p.xRot = Mth.lerp(k, p.xRot, x);
        p.yRot = Mth.lerp(k, p.yRot, y);
        p.zRot = Mth.lerp(k, p.zRot, z);
    }

    private static float ease(float t, float from, float len) {
        float s = Mth.clamp((t - from) / len, 0.0F, 1.0F);
        return s * s * (3.0F - 2.0F * s);
    }

    private static float pulse(float t, float at) {
        float d = (t - at) / 4.0F;
        return (float) Math.exp(-d * d);
    }
}
