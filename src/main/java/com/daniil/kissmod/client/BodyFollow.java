package com.daniil.kissmod.client;

import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;

import java.util.HashMap;
import java.util.Map;

/**
 * «Живой» слой поверх любой позы: тело тянется за руками и головой, конечности чуть запаздывают.
 * Вызывается последним — после основной позы и эмоций, поэтому работает для всех сцен сразу.
 *
 * Что делает:
 * 1. Инерция (inertia, отдельный вызов): голова, руки и ноги догоняют свою позу пружиной — с лёгким
 *    запаздыванием и маленьким «перелётом» в конце движения, а не мгновенно.
 * 2. Корпус поворачивается: за головой (на ~25% её поворота) и против тянущейся вперёд руки
 *    (тянешь правую — правое плечо уходит вперёд). Голова при этом смотрит туда же, куда смотрела.
 * 3. Наклон корпуса: руки вперёд — чуть наклоняется вперёд; руки вверх — чуть прогибается назад;
 *    смотрит вниз — сутулится. Ноги подправляются, чтобы стопы оставались на месте.
 * 4. Плечи: рука вверх — плечо поднимается, рука вперёд — плечо выдвигается; на вдохе плечи чуть вверх.
 * 5. Вторая, свободная рука уходит чуть назад для равновесия; бёдра переминаются, ноги переносят вес.
 *
 * Знаки (ванильная модель): body.yRot > 0 — корпус повёрнут вправо (правое плечо назад);
 * body.xRot > 0 — наклон вперёд (как присед, бёдра уходят назад, +z); руки/ноги xRot < 0 — вперёд.
 */
public final class BodyFollow {
    private BodyFollow() {}

    private static final class Spring {
        float lastT = -1;
        final float[] pos = new float[15], vel = new float[15];
    }

    private static final Map<Integer, Spring> SPRINGS = new HashMap<>();

    // пружины: частота (рад/тик) и затухание; голова мягче, руки живее
    private static final float W_HEAD = 0.9F, Z_HEAD = 0.75F;
    private static final float W_ARM = 1.1F, Z_ARM = 0.6F;
    private static final float W_LEG = 1.0F, Z_LEG = 0.8F;

    public static void apply(LivingEntity e, float a, float t, boolean standing, float breath, float sway,
                             ModelPart head, ModelPart body, ModelPart rArm, ModelPart lArm,
                             ModelPart rLeg, ModelPart lLeg) {
        if (a <= 0.0F) return;

        // вдох — плечи чуть вверх (работает и лёжа)
        rArm.y -= 0.15F * breath * a;
        lArm.y -= 0.15F * breath * a;
        if (!standing) return;

        float hR = reach(rArm.xRot), hL = reach(lArm.xRot);      // рука вперёд, 0..1
        float oR = overhead(rArm.xRot), oL = overhead(lArm.xRot); // рука над головой, 0..1

        // --- поворот корпуса ---
        float twist = 0.25F * Mth.clamp(head.yRot, -1.2F, 1.2F) - 0.16F * (hR - hL);
        twist = Mth.clamp(twist, -0.28F, 0.28F) * a;
        body.yRot += twist;
        head.yRot -= twist;                     // взгляд остаётся тем же
        rArm.z = Mth.sin(body.yRot) * 5.0F;     // плечи едут вместе с корпусом (как в ванильном ударе)
        rArm.x = -Mth.cos(body.yRot) * 5.0F;
        lArm.z = -Mth.sin(body.yRot) * 5.0F;
        lArm.x = Mth.cos(body.yRot) * 5.0F;
        rArm.yRot += twist;
        lArm.yRot += twist;
        rLeg.yRot += 0.3F * twist;              // бёдра поворачиваются меньше плеч
        lLeg.yRot += 0.3F * twist;

        // --- наклон корпуса ---
        float look = head.xRot;
        float lean = 0.10F * (hR + hL) * 0.5F - 0.07F * (oR + oL) * 0.5F
                + (look > 0 ? 0.20F * Math.min(look, 0.6F) : 0.12F * Math.max(look, -0.6F));
        lean = Mth.clamp(lean, -0.08F, 0.16F) * a;
        body.xRot += lean;
        head.xRot -= lean * 0.5F;               // часть наклона головы теперь делает спина
        float hip = 12.0F * Mth.sin(lean);      // бёдра уходят назад — ноги под ними, стопы на месте
        rLeg.z += hip;
        lLeg.z += hip;
        rLeg.xRot -= lean;
        lLeg.xRot -= lean;
        rArm.z += 2.0F * Mth.sin(lean);
        lArm.z += 2.0F * Mth.sin(lean);

        // --- плечи ---
        rArm.y -= 0.8F * oR * a;
        lArm.y -= 0.8F * oL * a;
        rArm.z -= 0.6F * hR * a;
        lArm.z -= 0.6F * hL * a;

        // --- свободная рука — противовес ---
        if (hR > 0.5F && Math.abs(lArm.xRot) < 0.5F) { lArm.xRot += 0.12F * hR * a; lArm.zRot -= 0.05F * hR * a; }
        if (hL > 0.5F && Math.abs(rArm.xRot) < 0.5F) { rArm.xRot += 0.12F * hL * a; rArm.zRot += 0.05F * hL * a; }

        // --- ноги: вес на сторону тянущейся руки, бёдра переминаются ---
        rLeg.xRot -= 0.08F * hR * a;
        lLeg.xRot -= 0.08F * hL * a;
        rLeg.zRot += 0.03F * sway * a;
        lLeg.zRot += 0.03F * sway * a;
        rLeg.y -= 0.2F * sway * a;
        lLeg.y += 0.2F * sway * a;
    }

    /** Насколько рука вытянута вперёд (горизонтально): 0 — вдоль тела, 1 — прямо вперёд. */
    private static float reach(float xRot) {
        float f = Mth.clamp(-xRot, 0.0F, Mth.PI);
        return Mth.sin(f);
    }

    /** Насколько рука поднята над головой: 0 — до горизонтали, 1 — вверх. */
    private static float overhead(float xRot) {
        return Mth.clamp((-xRot - 1.6F) / 1.0F, 0.0F, 1.0F);
    }

    /**
     * Инерция: голова, руки и ноги догоняют позу пружиной; при новой сцене/рывке времени — сразу на месте.
     * Вызывать ДО эмоционального слоя, чтобы дрожь и вздрагивания оставались резкими.
     * speed — во сколько раз пружины быстрее (для сцен с частыми мелкими движениями: жевание и т.п.).
     */
    public static void inertia(int id, float t, float speed, ModelPart head, ModelPart rArm, ModelPart lArm, ModelPart rLeg, ModelPart lLeg) {
        if (SPRINGS.size() > 64) SPRINGS.clear();
        Spring s = SPRINGS.computeIfAbsent(id, k -> new Spring());
        ModelPart[] parts = {head, rArm, lArm, rLeg, lLeg};
        float dt = t - s.lastT;
        boolean snap = s.lastT < 0 || dt < 0 || dt > 3.0F;
        if (dt > 0 || snap) s.lastT = t;
        for (int p = 0; p < 5; p++) {
            float w = (p == 0 ? W_HEAD : p < 3 ? W_ARM : W_LEG) * speed;
            float z = p == 0 ? Z_HEAD : p < 3 ? Z_ARM : Z_LEG;
            float[] target = {parts[p].xRot, parts[p].yRot, parts[p].zRot};
            for (int c = 0; c < 3; c++) {
                int i = p * 3 + c;
                if (snap) { s.pos[i] = target[c]; s.vel[i] = 0; continue; }
                if (dt > 0) {
                    int steps = Math.max(1, (int) Math.ceil(dt / 0.25F));
                    float h = dt / steps;
                    for (int k = 0; k < steps; k++) {
                        float acc = w * w * (target[c] - s.pos[i]) - 2.0F * z * w * s.vel[i];
                        s.vel[i] += acc * h;
                        s.pos[i] += s.vel[i] * h;
                    }
                }
            }
            parts[p].xRot = s.pos[p * 3];
            parts[p].yRot = s.pos[p * 3 + 1];
            parts[p].zRot = s.pos[p * 3 + 2];
        }
    }
}
