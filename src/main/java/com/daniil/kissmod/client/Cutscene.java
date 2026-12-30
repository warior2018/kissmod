package com.daniil.kissmod.client;

import com.daniil.kissmod.KissTimeline;
import com.daniil.kissmod.KissVariant;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Одна катсцена у одного из двух целующихся. У каждого варианта — своё движение камеры:
 * ORBIT — два облёта с переходом на другую сторону; DIP — один медленный облёт снизу;
 * BED — небольшой облёт вокруг кровати: от стороны отправителя через изножье на другую сторону.
 */
public final class Cutscene {
    public record Shot(Vec3 pos, float yaw, float pitch, float roll, float fovScale) {}

    public final int initiatorId, targetId;
    public long startTick;      // может сдвинуться вперёд при пропуске
    public final KissVariant variant;
    public final BlockPos bed;
    public final Vec3 lookAt;   // куда смотрит камера
    public final Vec3 u;        // от центра к отправителю (горизонтально)
    public final Vec3 along;    // для кровати: от ног к изголовью
    public float lockYaw;       // куда должен смотреть локальный игрок (у зрителя «на себя» — его же взгляд)
    public final int seed;
    public final KissTimeline.Timing tm; // тайминги этого варианта (с праздником, если юбилей)
    private final KissTimeline.Timing ptm; // тайминги пути камеры (без праздника)
    private final int celStart, celLen, tier; // юбилей 50/100: праздник с салютом после основной сцены
    public final int coverWho;           // перестрелка: кто бежит за укрытие (−1 — никто)
    public Vec3 cover = Vec3.ZERO;       // куда бежит

    public Cutscene(int initiatorId, int targetId, long startTick, Vec3 feetCenter, Vec3 u, boolean iAmInitiator,
                    KissVariant variant, BlockPos bed, int seed, int coverWho) {
        this.coverWho = coverWho;
        this.seed = seed;
        this.initiatorId = initiatorId;
        this.targetId = targetId;
        this.startTick = startTick;
        this.variant = variant;
        this.tm = KissTimeline.timing(variant, seed);
        this.celLen = KissTimeline.celebration(variant, seed);
        this.tier = KissTimeline.tierOf(seed);
        this.ptm = celLen > 0 ? KissTimeline.of(variant) : this.tm;
        this.celStart = ptm.shot2End();
        this.bed = bed;
        this.u = u.lengthSqr() < 1.0E-6 ? new Vec3(1, 0, 0) : u.normalize();

        Vec3 alongDir = new Vec3(-this.u.z, 0, this.u.x);
        if (variant == KissVariant.BED) {
            Minecraft mc = Minecraft.getInstance();
            BlockState st = mc.level != null ? mc.level.getBlockState(bed) : null;
            if (st != null && st.getBlock() instanceof BedBlock) {
                Direction f = st.getValue(BedBlock.FACING);
                alongDir = new Vec3(f.getStepX(), 0, f.getStepZ());
            }
        }
        this.along = alongDir;

        this.lookAt = switch (variant) {
            case ORBIT -> feetCenter.add(0, 1.55, 0);
            // лица встречаются над принявшим: DIP_KISS_REACH от ног ведущего (u смотрит на ведущего)
            case DIP -> feetCenter.add(this.u.scale(-(KissTimeline.DIP_KISS_REACH - KissTimeline.FACE_GAP))).add(0, KissTimeline.DIP_KISS_HEIGHT, 0);
            // «рядом» — головы на подушке; «сверху» — между лицом лежащего и головой сидящего
            case BED -> KissTimeline.bedScene(seed) == 1
                    ? feetCenter.add(0, 0.70, 0).add(this.along.scale(0.05))
                    : feetCenter.add(0, 0.30, 0).add(this.along.scale(0.25));
            // поглаживание: смотрим на руку над головой того, кого гладят (u смотрит на гладящего)
            case PAT -> feetCenter.add(this.u.scale(-KissTimeline.PAT_GAP * 0.5)).add(0, 1.75, 0);
            case FLOWER, FLOWER_KISS, GIVE -> feetCenter.add(0, 1.40, 0);   // руки с подарком между ними
            case SNOW -> feetCenter.add(0, 1.50, 0);
            case FOOD_JOY, FOOD_FEED, FOOD_HAND, FOOD_BAD -> feetCenter.add(0, 1.45, 0);
            // «на себя»: u — куда смотрит; камера — у рта
            case SELF_EAT, SELF_DRINK -> feetCenter.add(this.u.scale(0.25)).add(0, 1.5, 0);
        };
        Vec3 face = variant.isSelf() ? this.u : iAmInitiator ? this.u.reverse() : this.u;
        this.lockYaw = variant == KissVariant.BED
                ? (float) Math.toDegrees(Math.atan2(-this.along.x, this.along.z)) + 180.0F
                : (float) Math.toDegrees(Math.atan2(-face.x, face.z));
    }

    public double elapsed(float partialTick) {
        return (ClientKissState.clientTicks - startTick) + partialTick;
    }

    private static double smooth(double s) {
        s = Mth.clamp(s, 0.0, 1.0);
        return s * s * (3.0 - 2.0 * s);
    }

    // ---------- выбор камеры: обычная → слегка изменённая → статичные ракурсы ----------
    private enum CamMode { BASE, SHIFTED, STATIC }
    private boolean adjustChosen;
    private CamMode camMode = CamMode.BASE;
    private double phiAdjust, heightAdjust, scaleAdjust = 1.0;
    private boolean mirrorAdjust;
    private float fovJitter = 1.0F;
    private Vec3[] statics;
    private static final int STATIC_WINDOW = 60;  // смена статичного ракурса раз в 3 секунды
    private static final double GOOD = 0.85;      // «хорошо видно» — не меньше 85% времени

    /** Головы участников в момент e (для перестрелки — с учётом забега за укрытие). */
    private Vec3[] subjects(Level level, double e) {
        if (variant == KissVariant.BED || variant == KissVariant.DIP || variant == KissVariant.FOOD_FEED) {
            return new Vec3[]{lookAt};      // головы рядом — смотрим на точку встречи
        }
        Entity a = level.getEntity(initiatorId), b = level.getEntity(targetId);
        if (a == null || b == null) return new Vec3[]{lookAt};
        Vec3 pa = a.position(), pb = b.position();
        if (variant == KissVariant.SNOW && coverWho >= 0) {
            double run = KissTimeline.runProgress(e);
            if (coverWho == 0) pa = pa.lerp(cover, run); else pb = pb.lerp(cover, run);
        }
        return new Vec3[]{pa.add(0, 1.5, 0), pb.add(0, 1.5, 0)};
    }

    private static boolean visible(Level level, Vec3 from, Vec3[] targets) {
        for (Vec3 t : targets) {
            BlockHitResult hit = level.clip(new ClipContext(from, t, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE,
                    net.minecraft.world.phys.shapes.CollisionContext.empty()));
            if (hit.getType() != HitResult.Type.MISS) return false;
        }
        return true;
    }

    private static Vec3 rotateAround(Vec3 p, Vec3 c, double phiDeg, double up) {
        Vec3 rel = p.subtract(c);
        double ph = Math.toRadians(phiDeg), co = Math.cos(ph), si = Math.sin(ph);
        return c.add(rel.x * co - rel.z * si, rel.y + up, rel.x * si + rel.z * co);
    }

    /**
     * Вариант пути: зеркально (на другую сторону пары), дальше/ближе (scale), повёрнут на phi и поднят на up.
     */
    private Vec3 transform(Vec3 p, double phiDeg, double up, boolean mirror, double scale) {
        Vec3 rel = p.subtract(lookAt);
        if (mirror) {
            Vec3 v = new Vec3(-u.z, 0, u.x);
            double vc = rel.x * v.x + rel.z * v.z;
            rel = rel.subtract(v.scale(2 * vc));
        }
        rel = new Vec3(rel.x * scale, rel.y, rel.z * scale);
        return rotateAround(lookAt.add(rel), lookAt, phiDeg, up);
    }

    /** Доля времени, когда с пути (повёрнутого на phi и поднятого на up) видно всех участников. */
    private double pathScore(Level level, double phiDeg, double up) {
        return pathScore(level, phiDeg, up, false, 1.0);
    }

    private double pathScore(Level level, double phiDeg, double up, boolean mirror, double scale) {
        int n = 10, ok = 0, miss = 0;
        int maxMiss = n - (int) Math.ceil(GOOD * n);   // больше промахов — путь уже не «хороший», дальше не считаем
        for (int i = 0; i < n; i++) {
            double e = ptm.shot1Start() + (ptm.shot2End() - ptm.shot1Start()) * (i + 0.5) / n;
            Vec3 base = rawPos(e);
            boolean hit = false;
            if (base != null) {
                Vec3 p = transform(base, phiDeg, up, mirror, scale);
                net.minecraft.core.BlockPos bp = net.minecraft.core.BlockPos.containing(p);
                hit = level.getBlockState(bp).getCollisionShape(level, bp).isEmpty()   // не в блоке
                        && visible(level, p, subjects(level, e));
            }
            if (hit) ok++;
            else if (++miss > maxMiss) return (double) ok / n;
        }
        return (double) ok / n;
    }

    /**
     * Перебираем варианты пути (сторона, поворот, высота, дальность), оставляем те, откуда обоих хорошо
     * видно, берём 3 лучших — и из них случайный (по seed сцены, у всех зрителей одинаково).
     * Если хороших нет — статичные ракурсы со сменой раз в 3 секунды.
     */
    private void chooseCamera(Level level) {
        adjustChosen = true;
        java.util.Random rnd = new java.util.Random(seed * 31L + 7);
        fovJitter = 0.95F + 0.10F * rnd.nextFloat();
        if (variant == KissVariant.FOOD_FEED || variant.isSelf()) return; // у них свой путь
        record Cand(double phi, double up, boolean mirror, double scale, double score) {}
        java.util.List<Cand> good = new java.util.ArrayList<>();
        for (boolean mirror : new boolean[]{false, true}) {
            for (double scale : new double[]{1.0, 0.85, 1.15}) {
                for (double phi : new double[]{0, 20, -20, 40, -40}) {
                    for (double up : new double[]{0, 0.5, 1.0}) {
                        double vis = pathScore(level, phi, up, mirror, scale);
                        if (vis < GOOD) continue;
                        // чем ближе к задуманному пути, тем лучше; но зеркало и дальность почти бесплатны
                        double score = vis - 0.004 * Math.abs(phi) - 0.06 * up - 0.15 * Math.abs(scale - 1.0)
                                - (mirror ? 0.02 : 0.0);
                        good.add(new Cand(phi, up, mirror, scale, score));
                    }
                }
            }
        }
        if (good.isEmpty()) {
            buildStatics(level);
            camMode = CamMode.STATIC;
            return;
        }
        good.sort((x, y) -> Double.compare(y.score(), x.score()));
        // 3 лучших, но непохожих друг на друга (иначе выбор «из трёх» — это один и тот же кадр)
        java.util.List<Cand> top = new java.util.ArrayList<>();
        for (Cand c : good) {
            boolean similar = false;
            for (Cand o : top) {
                if (o.mirror() == c.mirror() && Math.abs(o.phi() - c.phi()) < 25 && Math.abs(o.scale() - c.scale()) < 0.2) {
                    similar = true;
                    break;
                }
            }
            if (!similar) top.add(c);
            if (top.size() == 3) break;
        }
        Cand pick = top.get(rnd.nextInt(top.size()));
        camMode = CamMode.SHIFTED;
        phiAdjust = pick.phi();
        heightAdjust = pick.up();
        mirrorAdjust = pick.mirror();
        scaleAdjust = pick.scale();
    }

    /** Для каждого 3-секундного отрезка — точка, откуда весь отрезок лучше всего видно обоих. */
    private void buildStatics(Level level) {
        int windows = (int) Math.ceil((ptm.shot2End() - ptm.shot1Start()) / (double) STATIC_WINDOW);
        statics = new Vec3[windows];
        double prevAng = Double.NaN;
        for (int w = 0; w < windows; w++) {
            double t0 = ptm.shot1Start() + w * STATIC_WINDOW;
            double t1 = Math.min(ptm.shot2End(), t0 + STATIC_WINDOW);
            double[] times = {t0 + 2, (t0 + t1) / 2, t1 - 2};
            Vec3 center = mid(subjects(level, (t0 + t1) / 2));
            double bestScore = -1e9, bestAng = 0;
            Vec3 best = null;
            for (double r : new double[]{2.6, 3.4, 4.2}) {
                for (int ang = 0; ang < 360; ang += 30) {
                    for (double h : new double[]{0.4, 1.1, 1.9}) {
                        double rad = Math.toRadians(ang);
                        Vec3 p = center.add(Math.cos(rad) * r, h, Math.sin(rad) * r);
                        net.minecraft.core.BlockPos bp = net.minecraft.core.BlockPos.containing(p);
                        if (!level.getBlockState(bp).getCollisionShape(level, bp).isEmpty()) continue; // не в блоке
                        int vis = 0;
                        for (double tt : times) if (visible(level, p, subjects(level, tt))) vis++;
                        double score = vis * 10.0 - Math.abs(r - 3.4) - 0.6 * Math.abs(h - 1.1);
                        if (!Double.isNaN(prevAng)) {
                            double d = Math.abs(((ang - prevAng) % 360 + 540) % 360 - 180);
                            if (d < 50) score -= 3.0;                  // соседние ракурсы — разные
                        }
                        if (score > bestScore) { bestScore = score; best = p; bestAng = ang; }
                    }
                }
            }
            statics[w] = best != null ? best : center.add(3.0, 1.2, 0);
            prevAng = bestAng;
        }
    }

    private static Vec3 mid(Vec3[] pts) {
        Vec3 c = Vec3.ZERO;
        for (Vec3 p : pts) c = c.add(p);
        return c.scale(1.0 / pts.length);
    }

    /** Базовая точка камеры в момент e (без обхода, тряски и стен) — для выбора обхода. */
    private Vec3 rawPos(double e) {
        Shot s = computeShotRaw(e);
        return s == null ? null : s.pos();
    }

    /**
     * «На себя»: начинаем совсем близко у рта и, кружась, постепенно отдаляемся; камера кренится в сторону,
     * куда летит. Варианты: 0 — спираль против часовой, 1 — по часовой, 2 — крупный план спереди → общий
     * с другой стороны.
     */
    private Shot selfShot(double e, Level level, Entity viewer) {
        KissTimeline.SelfPlan plan = KissTimeline.selfPlan(seed);
        double s = Mth.clamp((e - ptm.shot1Start()) / (ptm.shot2End() - ptm.shot1Start()), 0.0, 1.0);
        Vec3 chest = lookAt.add(0, -0.35, 0);
        double ang, r, h, roll;
        Vec3 target;
        if (plan.camVariant() == 2) {
            if (s < 0.5) {
                double k = smooth(s / 0.5);
                ang = Mth.lerp(k, 15.0, 40.0); r = Mth.lerp(k, 0.8, 1.3); h = Mth.lerp(k, 0.0, 0.15); roll = 2.0;
                target = lookAt;
            } else {
                double k = smooth((s - 0.5) / 0.5);
                ang = Mth.lerp(k, 200.0, 260.0); r = Mth.lerp(k, 3.0, 3.8); h = Mth.lerp(k, 0.6, 1.0); roll = -4.0;
                target = lookAt.lerp(chest, 0.6);
            }
        } else {
            double dir = plan.camVariant() == 0 ? 1.0 : -1.0;
            double k = smooth(s);
            ang = 25.0 * dir + 300.0 * dir * k;
            r = Mth.lerp(Math.pow(k, 1.2), 0.75, 3.6);
            h = Mth.lerp(k, 0.05, 1.0);
            double speed = 4.0 * s * (1.0 - s);                          // быстрее всего — в середине
            roll = dir * (3.0 + 7.0 * speed);                            // крен в сторону поворота
            target = lookAt.lerp(chest, k);
        }
        double rad = Math.toRadians(ang);
        Vec3 v = new Vec3(-u.z, 0, u.x);
        Vec3 dirVec = u.scale(Math.cos(rad)).add(v.scale(Math.sin(rad)));
        Vec3 pos = target.add(dirVec.scale(r)).add(0, h, 0);
        BlockHitResult hit = level.clip(new ClipContext(target, pos, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, viewer));
        if (hit.getType() != HitResult.Type.MISS) {
            Vec3 d = pos.subtract(target);
            pos = target.add(d.normalize().scale(Math.max(0.4, hit.getLocation().distanceTo(target) - 0.2)));
        }
        Vec3 d = target.subtract(pos);
        double horiz = Math.sqrt(d.x * d.x + d.z * d.z);
        float fov = (float) Mth.lerp(s, 0.85, 0.95);
        return new Shot(pos, (float) Math.toDegrees(Math.atan2(-d.x, d.z)), (float) -Math.toDegrees(Math.atan2(d.y, horiz)),
                (float) roll, fov);
    }

    /**
     * Еда, сцена 2: облёт сбоку → резкий спиральный прокрут (оборот вокруг пары + вокруг своей оси, вниз) →
     * новая сцена: сидят на земле, камера спереди низко и медленно облетает.
     */
    private Shot feedShot(double e, Level level, Entity viewer) {
        Vec3 v = new Vec3(-u.z, 0, u.x);
        Vec3 target, pos;
        float roll, fov;
        if (e < KissTimeline.FEED_CUT) {
            target = lookAt;
            double k = smooth((e - ptm.shot1Start()) / (KissTimeline.FEED_SPIN - ptm.shot1Start()));
            double phi = Mth.lerp(k, 100.0, 135.0);                // со стороны получателя — видно, что дают
            double r = Mth.lerp(k, 2.6, 2.2), h = Mth.lerp(k, 0.35, 0.15);
            roll = (float) Mth.lerp(k, 1.5, 0.0);
            fov = (float) Mth.lerp(k, 0.92, 0.86);
            if (e >= KissTimeline.FEED_SPIN) {
                // спираль: ускоряющийся оборот вокруг пары, камера крутится вокруг своей оси и уходит вниз
                double s = (e - KissTimeline.FEED_SPIN) / (KissTimeline.FEED_CUT - KissTimeline.FEED_SPIN);
                double sp = s * s;
                phi += 360.0 * sp;
                r -= 0.6 * sp;
                h -= 0.8 * sp;
                roll += (float) (360.0 * sp);
                fov *= (float) (1.0 + 0.35 * sp);
            }
            double pr = Math.toRadians(phi);
            pos = target.add(u.scale(Math.cos(pr) * r)).add(v.scale(Math.sin(pr) * r)).add(0, h, 0);
        } else {
            // сидят: второй впереди первого и смотрит от него (то есть в сторону −u); снимаем спереди, низко
            Vec3 seat = lookAt.add(0, -1.45, 0).add(u.scale(KissTimeline.gapFor(KissVariant.FOOD_FEED))).add(u.scale(-KissTimeline.SIT_FRONT));
            target = seat.add(0, 1.0 - KissTimeline.SIT_DROP_FRONT + 0.40, 0).add(u.scale(0.20)); // между головами
            double k = smooth((e - KissTimeline.FEED_CUT) / (ptm.shot2End() - KissTimeline.FEED_CUT));
            double phi = Math.toRadians(Mth.lerp(k, -35.0, 25.0));          // спереди, медленно слева направо
            Vec3 front = u.reverse();
            Vec3 dir = front.scale(Math.cos(phi)).add(v.scale(Math.sin(phi)));
            double r = Mth.lerp(k, 2.3, 1.9);
            pos = target.add(dir.scale(r)).add(0, Mth.lerp(k, 0.35, 0.2), 0);
            roll = 0.0F;
            fov = (float) Mth.lerp(k, 0.9, 0.82);
        }
        BlockHitResult hit = level.clip(new ClipContext(target, pos, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, viewer));
        if (hit.getType() != HitResult.Type.MISS) {
            Vec3 d = pos.subtract(target);
            pos = target.add(d.normalize().scale(Math.max(0.6, hit.getLocation().distanceTo(target) - 0.25)));
        }
        Vec3 d = target.subtract(pos);
        double horiz = Math.sqrt(d.x * d.x + d.z * d.z);
        return new Shot(pos, (float) Math.toDegrees(Math.atan2(-d.x, d.z)),
                (float) -Math.toDegrees(Math.atan2(d.y, horiz)), roll, fov);
    }

    /** Базовый путь камеры для сцены (как задуман) — позиция, наклон и зум. */
    private Shot pathShot(double e) {
        double whole = (e - ptm.shot1Start()) / (ptm.shot2End() - ptm.shot1Start());

        Vec3 pos;
        float roll, fov;
        switch (variant) {
            case DIP -> {
                // один длинный облёт со стороны отправителя на сторону принявшего, камера чуть снизу
                double k = smooth(whole);
                Vec3 v = new Vec3(-u.z, 0, u.x);
                double phi = Math.toRadians(Mth.lerp(k, 55.0, 140.0));
                double r = Mth.lerp(k, 3.0, 2.3);
                double h = Mth.lerp(k, 0.05, -0.35);
                pos = lookAt.add(u.scale(Math.cos(phi) * r)).add(v.scale(Math.sin(phi) * r)).add(0, h, 0);
                roll = (float) Mth.lerp(k, 2.5, -1.5);
                fov = (float) Mth.lerp(k, 0.92, 0.80);
            }
            case FOOD_FEED -> {
                pos = lookAt.add(u.scale(2.4)).add(0, 0.3, 0); roll = 0; fov = 1; // её путь — feedShot
            }
            case SELF_EAT, SELF_DRINK -> {
                pos = lookAt.add(u.scale(1.5)); roll = 0; fov = 1;                    // их путь — selfShot
            }
            case PAT, FLOWER, FLOWER_KISS, GIVE, SNOW, FOOD_JOY, FOOD_HAND, FOOD_BAD -> {
                // спокойный полуоблёт сбоку на уровне голов (для снежка — дальше, они стоят шире)
                double k = smooth(whole);
                Vec3 v = new Vec3(-u.z, 0, u.x);
                // передача: начинаем почти сбоку со стороны получателя — видно лицо и руки дарящего и сам подарок
                double phi = variant.isHandOver()
                        ? Math.toRadians(Mth.lerp(k, 100.0, 140.0))
                        : Math.toRadians(Mth.lerp(k, 65.0, 115.0));
                double far = variant == KissVariant.SNOW ? (coverWho >= 0 ? 1.6 : 0.8) : variant == KissVariant.FOOD_JOY ? 0.7 : 0.0; // кружится — шире
                double r = Mth.lerp(k, 2.6, 2.1) + far;
                pos = lookAt.add(u.scale(Math.cos(phi) * r)).add(v.scale(Math.sin(phi) * r)).add(0, Mth.lerp(k, 0.35, 0.1), 0);
                roll = (float) Mth.lerp(k, 1.5, 0.0);
                fov = (float) Mth.lerp(k, 0.92, 0.85);
            }
            case BED -> {
                // Два плана с разных сторон кровати, камера низко — на уровне лиц, а не сверху.
                // phi — угол от бока кровати: 0° — ровно сбоку, + — к изголовью, − — к ногам.
                boolean second = e >= ptm.switchAt();
                double s = second
                        ? (e - ptm.switchAt()) / (ptm.shot2End() - ptm.switchAt())
                        : (e - ptm.shot1Start()) / (ptm.switchAt() - ptm.shot1Start());
                double k = smooth(s);
                Vec3 side = new Vec3(-along.z, 0, along.x);
                if (((seed >>> 6) & 1) == 1) side = side.reverse();
                if (second) side = side.reverse();                     // второй план — с другой стороны
                double phi, r, h;
                if (KissTimeline.bedScene(seed) == 1) {
                    // «сверху»: 1-й план — спереди-сбоку от сидящего (видно его лицо и лицо лежащего),
                    // медленно подъезжаем, пока он наклоняется; 2-й — крупно у лиц во время поцелуя
                    phi = second ? Mth.lerp(k, 60.0, 30.0) : Mth.lerp(k, 10.0, 42.0);
                    r = second ? Mth.lerp(k, 1.55, 1.9) : Mth.lerp(k, 2.6, 2.0);
                    h = second ? Mth.lerp(k, 0.05, 0.35) : Mth.lerp(k, 0.55, 0.30);
                } else {
                    // «рядом»: 1-й план — от ног вдоль тел к лицам; 2-й — с другой стороны у изголовья
                    phi = second ? Mth.lerp(k, 50.0, 22.0) : Mth.lerp(k, -45.0, 10.0);
                    r = second ? Mth.lerp(k, 1.6, 1.9) : Mth.lerp(k, 2.6, 2.0);
                    h = second ? Mth.lerp(k, 0.35, 0.60) : Mth.lerp(k, 1.0, 0.55);
                }
                double ph = Math.toRadians(phi);
                Vec3 dir = side.scale(Math.cos(ph)).add(along.scale(Math.sin(ph)));
                pos = lookAt.add(dir.scale(r)).add(0, h, 0);
                roll = (float) ((second ? -1.0 : 1.0) * Mth.lerp(k, 2.0, 0.5));
                fov = (float) Mth.lerp(k, second ? 0.80 : 0.92, second ? 0.86 : 0.82);
            }
            default -> {
                // ORBIT: два одинаковых облёта, второй — с противоположной стороны
                boolean second = e >= ptm.switchAt();
                double s = second
                        ? (e - ptm.switchAt()) / (ptm.shot2End() - ptm.switchAt())
                        : (e - ptm.shot1Start()) / (ptm.switchAt() - ptm.shot1Start());
                double k = smooth(s);
                Vec3 dirU = second ? u.reverse() : u;
                Vec3 dirV = new Vec3(-dirU.z, 0, dirU.x);
                double phi = Math.toRadians(Mth.lerp(k, 28.0, 112.0));
                double r = Mth.lerp(k, 3.3, 2.3);
                double h = Mth.lerp(k, 0.85, 0.15);
                pos = lookAt.add(dirU.scale(Math.cos(phi) * r)).add(dirV.scale(Math.sin(phi) * r)).add(0, h, 0);
                roll = (float) ((second ? -1.0 : 1.0) * Mth.lerp(k, 3.0, 1.0));
                fov = (float) Mth.lerp(k, 0.9, 0.78);
            }
        }

        return new Shot(pos, 0.0F, 0.0F, roll, fov);
    }

    /** Базовая позиция камеры по пути сцены (без обхода препятствий, тряски и стен). */
    private Shot computeShotRaw(double e) {
        if (e < ptm.shot1Start() || e >= ptm.shot2End()) return null;
        return pathShot(e);
    }

    /** Положение камеры в этот кадр или null, если сейчас обычная камера. */
    public Shot computeShot(float partialTick, Level level, Entity viewer) {
        double e = elapsed(partialTick);
        if (e < tm.shot1Start() || e >= tm.shot2End()) return null;
        if (celLen > 0 && e >= celStart) return celebrationShot(e, level, viewer);
        if (variant == KissVariant.FOOD_FEED) {
            Shot s = feedShot(e, level, viewer);
            if (s != null) return s;
        }
        if (variant.isSelf()) return selfShot(e, level, viewer);
        Shot path = pathShot(e);
        Vec3 pos = path.pos();
        float roll = path.roll(), fov = path.fovScale();
        // выбор камеры (один раз): обычная → слегка изменённая → статичные ракурсы
        if (!adjustChosen) chooseCamera(level);
        if (camMode == CamMode.STATIC) {
            int w = (int) Math.max(0, Math.min(statics.length - 1, (e - ptm.shot1Start()) / STATIC_WINDOW));
            Vec3 sp = statics[w];
            Vec3 target = mid(subjects(level, e));          // следим за участниками
            Vec3 dd = target.subtract(sp);
            double hz = Math.sqrt(dd.x * dd.x + dd.z * dd.z);
            return new Shot(sp, (float) Math.toDegrees(Math.atan2(-dd.x, dd.z)),
                    (float) -Math.toDegrees(Math.atan2(dd.y, hz)), 0.0F, 0.92F);
        }
        if (camMode == CamMode.SHIFTED) {
            pos = transform(pos, phiAdjust, heightAdjust, mirrorAdjust, scaleAdjust);
            if (mirrorAdjust) roll = -roll;
        }
        fov *= fovJitter;

        // лёгкая «ручная» камера
        double t = e * 0.05 + (seed & 63);
        pos = pos.add(Math.sin(t * 1.3) * 0.02, Math.sin(t * 1.7 + 1.0) * 0.015, Math.cos(t * 1.1) * 0.02);

        // не залезаем в стены
        BlockHitResult hit = level.clip(new ClipContext(lookAt, pos, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, viewer));
        if (hit.getType() != HitResult.Type.MISS) {
            Vec3 d = pos.subtract(lookAt);
            double dist = hit.getLocation().distanceTo(lookAt);
            pos = lookAt.add(d.normalize().scale(Math.max(0.6, dist - 0.25)));
        }

        Vec3 d = lookAt.subtract(pos);
        double horiz = Math.sqrt(d.x * d.x + d.z * d.z);
        float yaw = (float) Math.toDegrees(Math.atan2(-d.x, d.z));
        float pitch = (float) -Math.toDegrees(Math.atan2(d.y, horiz));
        return new Shot(pos, yaw, pitch, roll, fov);
    }

    /**
     * Праздник 50/100: камера отлетает назад и вверх, показывает салют и большое число над парой,
     * потом возвращается к паре и держит её не меньше 1.5–2 секунд.
     */
    private Shot celebrationShot(double e, Level level, Entity viewer) {
        double c = e - celStart;                         // 0..celLen
        boolean big = tier >= 4;
        Vec3 v = new Vec3(-u.z, 0, u.x);
        if ((seed & 64) != 0) v = v.reverse();
        // откуда начинаем — последняя точка обычного пути (плавный стык)
        Shot last = pathShot(ptm.shot2End() - 0.01);
        Vec3 near = mirrorAdjust || camMode == CamMode.SHIFTED
                ? transform(last.pos(), phiAdjust, heightAdjust, mirrorAdjust, scaleAdjust) : last.pos();
        if (camMode == CamMode.STATIC && statics != null) near = statics[statics.length - 1];
        // общий план: дальше и выше, смотрим на пару и небо над ней
        double r = big ? 13.0 : 10.0, h = big ? 6.0 : 4.5;
        Vec3 wide = lookAt.add(v.scale(r * 0.8)).add(u.scale(r * 0.6)).add(0, h, 0);
        Vec3 sky = lookAt.add(0, big ? 7.0 : 5.5, 0);
        // возвращаемся с другой стороны — крупно, на уровне лиц
        Vec3 back = lookAt.add(v.scale(-2.3)).add(u.scale(0.6)).add(0, 0.25, 0);

        int pull = 35, hold = celLen - 35 - 55, ret = 25;   // отлёт, салют, возврат; остаток — держим пару
        Vec3 pos, look;
        float roll, fov;
        if (c < pull) {
            double k = smooth(c / pull);
            pos = near.lerp(wide, k);
            look = lookAt.lerp(sky, k);
            roll = (float) Mth.lerp(k, last.roll(), 0.0);
            fov = (float) Mth.lerp(k, last.fovScale(), 1.05);
        } else if (c < pull + hold) {
            double d = (c - pull) / hold;
            pos = wide.add(v.scale(Math.sin(d * Math.PI) * 0.8));   // медленно плывёт вбок
            look = sky;
            roll = 0.0F;
            fov = 1.05F;
        } else if (c < pull + hold + ret) {
            double k = smooth((c - pull - hold) / ret);
            pos = wide.lerp(back, k);
            look = sky.lerp(lookAt, k);
            roll = (float) (k * 1.5);
            fov = (float) Mth.lerp(k, 1.05, 0.85);
        } else {
            double d = (c - pull - hold - ret) / (celLen - pull - hold - ret);
            pos = back.add(v.scale(-0.3 * d));                    // держим пару, чуть отъезжая
            look = lookAt;
            roll = 1.5F;
            fov = 0.85F;
        }
        // стены: не дальше, чем видно от пары
        BlockHitResult hit = level.clip(new ClipContext(lookAt, pos, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, viewer));
        if (hit.getType() != HitResult.Type.MISS) {
            Vec3 d = pos.subtract(lookAt);
            double dist = hit.getLocation().distanceTo(lookAt);
            pos = lookAt.add(d.normalize().scale(Math.max(0.6, dist - 0.25)));
        }
        Vec3 d = look.subtract(pos);
        double horiz = Math.sqrt(d.x * d.x + d.z * d.z);
        return new Shot(pos, (float) Math.toDegrees(Math.atan2(-d.x, d.z)),
                (float) -Math.toDegrees(Math.atan2(d.y, horiz)), roll, fov);
    }
}
