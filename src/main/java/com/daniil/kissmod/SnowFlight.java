package com.daniil.kissmod;

import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

import java.util.HashMap;
import java.util.Map;

/**
 * Полёт снежков в перестрелке. Считается одинаково на сервере и у каждого клиента (по одним и тем же блокам
 * и позициям), поэтому все видят одну и ту же траекторию, попадание или удар в стену.
 * Дугу выбираем самую низкую из тех, что проходят без препятствий; если ни одна не проходит — снежок
 * летит по низкой дуге и разбивается о первое препятствие (то есть шанс попасть «урезается» стенами).
 */
public final class SnowFlight {
    private SnowFlight() {}

    public static final int FLIGHT = 8;                                    // тиков в полёте
    private static final double[] APEX = {0.2, 0.45, 0.75};               // только почти горизонтальные броски
    private static final int SAMPLES = 12;

    public record Flight(Vec3 from, Vec3 to, double apex, boolean blocked, Vec3 impact, double impactS) {
        public Vec3 at(double s) {
            Vec3 p = from.lerp(to, s);
            return p.add(0, 4.0 * apex * s * (1.0 - s), 0);
        }
    }

    /** Где стоит участник (0 — первый, 1 — второй) с учётом забега за укрытие. */
    public static Vec3 posOf(int who, double t, int coverWho, Vec3 posA, Vec3 posB, Vec3 cover) {
        Vec3 base = who == 0 ? posA : posB;
        return who == coverWho ? base.lerp(cover, KissTimeline.runProgress(t)) : base;
    }

    private static final Map<Long, Flight> CACHE = new HashMap<>();
    private static final Map<Integer, int[][]> EFFECTIVE = new HashMap<>();

    /** Полёт броска номер idx. */
    public static synchronized Flight get(Level level, int seed, int idx, int[] th, int coverWho,
                                          Vec3 posA, Vec3 posB, Vec3 cover) {
        long key = ((long) seed << 8) ^ idx;
        Flight f = CACHE.get(key);
        if (f != null) return f;
        if (CACHE.size() > 512) CACHE.clear();
        int thrower = th[1], target = 1 - th[1];
        Vec3 me = posOf(thrower, th[0], coverWho, posA, posB, cover);
        Vec3 him = posOf(target, th[0] + FLIGHT, coverWho, posA, posB, cover);
        Vec3 dir = new Vec3(him.x - me.x, 0, him.z - me.z);
        dir = dir.lengthSqr() < 1e-6 ? new Vec3(0, 0, 1) : dir.normalize();
        Vec3 right = new Vec3(-dir.z, 0, dir.x);
        Vec3 from = me.add(0, 1.55, 0).add(dir.scale(0.35)).add(right.scale(0.3));   // из правой руки
        boolean miss = th[2] == 1;
        Vec3 to = miss
                ? him.add(dir.scale(0.9)).add(0, 0.4, 0)     // промах — за спину
                : him.add(0, 1.2, 0).subtract(dir.scale(0.25)); // в грудь
        // промах по тому, кто за укрытием, — нарочно низкой дугой в стену
        boolean intoWall = miss && target == coverWho && th[0] >= KissTimeline.RUN_END;
        f = null;
        if (!intoWall) {
            for (double apex : APEX) {
                if (firstHit(level, from, to, apex) < 0) { f = new Flight(from, to, apex, false, to, 1.0); break; }
            }
        }
        if (f == null) {
            double s = firstHit(level, from, to, APEX[0]);
            Flight low = new Flight(from, to, APEX[0], s >= 0, to, s >= 0 ? s : 1.0);
            f = s >= 0 ? new Flight(from, to, APEX[0], true, low.at(s), s) : low;
        }
        CACHE.put(key, f);
        return f;
    }

    /** Где по дуге первое препятствие (0..1) или −1, если путь чист. */
    private static double firstHit(Level level, Vec3 from, Vec3 to, double apex) {
        Flight tmp = new Flight(from, to, apex, false, to, 1.0);
        Vec3 prev = from;
        for (int i = 1; i <= SAMPLES; i++) {
            double s = (double) i / SAMPLES;
            Vec3 p = tmp.at(s);
            BlockHitResult hit = level.clip(new ClipContext(prev, p, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE,
                    CollisionContext.empty()));
            if (hit.getType() != HitResult.Type.MISS) {
                double seg = prev.distanceTo(p);
                double part = seg < 1e-6 ? 0 : prev.distanceTo(hit.getLocation()) / seg;
                return (i - 1 + part) / SAMPLES;
            }
            prev = p;
        }
        return -1;
    }

    /** План бросков с учётом препятствий: если снежок разбился о стену — это промах. */
    public static synchronized int[][] effective(Level level, int seed, int coverWho, Vec3 posA, Vec3 posB, Vec3 cover) {
        int key = seed * 7 + coverWho;
        int[][] cached = EFFECTIVE.get(key);
        if (cached != null) return cached;
        if (EFFECTIVE.size() > 64) EFFECTIVE.clear();
        int[][] plan = KissTimeline.snowThrows(seed, coverWho);
        int[][] out = new int[plan.length][];
        for (int i = 0; i < plan.length; i++) {
            out[i] = plan[i].clone();
            if (get(level, seed, i, plan[i], coverWho, posA, posB, cover).blocked()) out[i][2] = 1;
        }
        EFFECTIVE.put(key, out);
        return out;
    }
}
