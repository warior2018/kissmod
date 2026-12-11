package com.daniil.kissmod;

/** Все тайминги и размеры в одном месте (тики: 20 тиков = 1 секунда). */
public final class KissTimeline {
    private KissTimeline() {}

    public static final int SHOT1_START = 12;     // 0..12: экран уходит в чёрное
    public static final int SHOT_LENGTH = 106;    // каждый ракурс ≈ 5.3 с (было 56 = 2.8 с, +2.5 с)
    public static final int SWITCH = SHOT1_START + SHOT_LENGTH;     // 118: смена на противоположную сторону
    public static final int SHOT2_END = SWITCH + SHOT_LENGTH;       // 224: камера возвращается игроку
    public static final int FADE_OUT_START = SHOT2_END - 10;        // 214: начинаем затемнять в конце
    public static final int TOTAL = SHOT2_END + 8;                  // 232: выход из чёрного (≈ 11.6 с всего)

    /** Тайминги одной сцены (у поглаживания — своя, короче). */
    public record Timing(int shot1Start, int switchAt, int fadeOutStart, int shot2End, int total) {}
    public static final Timing KISS = new Timing(SHOT1_START, SWITCH, FADE_OUT_START, SHOT2_END, TOTAL);
    public static final Timing PAT = new Timing(12, 80, 132, 142, 150);  // ≈ 7.5 с
    // у действий switchAt — момент передачи предмета / броска снежка
    public static final Timing FLOWER = new Timing(12, 50, 142, 152, 160); // ≈ 8 с
    public static final Timing FLOWER_KISS = new Timing(12, 50, 162, 172, 180); // ≈ 9 с, в конце поцелуй
    public static final int FLOWER_KISS_AT = 118;            // тянется поцеловать в щёку
    public static final Timing GIVE = new Timing(12, 50, 122, 132, 140);   // ≈ 7 с
    public static final Timing SNOW = new Timing(12, 30, 110, 120, 128);  // ≈ 6.5 с — перестрелка
    /**
     * Перестрелка снежками: каждый раз своя. По одному числу seed (его выбирает сервер и шлёт всем) каждый
     * строит одинаковый план: длина 10–15 с, броски {тик, кто: 0 — первый / 1 — второй, промах: 0/1}.
     * Попадание (или промах рядом) — через SNOW_HIT_DELAY тиков.
     */
    public record SnowPlan(Timing tm, int[][] throwsList) {}
    private static final java.util.Map<Integer, SnowPlan> SNOW_PLANS = new java.util.HashMap<>();

    public static synchronized SnowPlan snowPlan(int seed) {
        SnowPlan cached = SNOW_PLANS.get(seed);
        if (cached != null) return cached;
        if (SNOW_PLANS.size() > 64) SNOW_PLANS.clear();
        java.util.Random r = new java.util.Random(seed);
        int total = 200 + r.nextInt(101);                       // 10–15 секунд
        int lastThrow = total - 34;
        java.util.List<int[]> list = new java.util.ArrayList<>();
        int t = 30, who = 0;                                     // первым всегда бросает тот, кто начал
        while (t <= lastThrow) {
            boolean miss = list.size() > 0 && r.nextFloat() < 0.25F;   // первый бросок всегда попадает
            list.add(new int[]{t, who, miss ? 1 : 0});
            if (r.nextFloat() < 0.15F && t + 2 <= lastThrow) {         // иногда оба бросают одновременно
                list.add(new int[]{t + 2, 1 - who, r.nextFloat() < 0.25F ? 1 : 0});
            }
            if (r.nextFloat() < 0.2F) t += 8 + r.nextInt(4);           // тот же бросает ещё раз — быстро
            else { t += 12 + r.nextInt(10); who = 1 - who; }          // ответный бросок
        }
        SnowPlan plan = new SnowPlan(new Timing(12, 30, total - 18, total - 8, total), list.toArray(new int[0][]));
        SNOW_PLANS.put(seed, plan);
        return plan;
    }

    /** Как жертва была повёрнута к зачинщику: 0 — лицом, 1 — боком, 2 — спиной (по углу, в радианах). */
    public static int facingKind(float turn) {
        double d = Math.abs(Math.toDegrees(turn));
        return d < 60 ? 0 : d < 125 ? 1 : 2;
    }

    public static final int FIRST_HIT = 38;               // первое попадание (бросок 30 + полёт 8)
    public static final int RUN_START = 44, RUN_END = 62; // забег за укрытие (после первого попадания)
    public static final double COVER_RADIUS = 7.0;   // на 2 блока дальше, чем было

    /**
     * План бросков с учётом укрытия. coverWho: −1 — укрытия нет, 0/1 — кто за него бежит.
     * Пока бежит — сам не бросает, а в него мажут; из-за укрытия чуть больше половины бросков в него — в стену.
     */
    public static synchronized int[][] snowThrows(int seed, int coverWho) {
        int[][] base = snowPlan(seed).throwsList();
        if (coverWho < 0) return base;
        int key = seed * 31 + 7 + coverWho;
        SnowPlan cached = SNOW_COVER.get(key);
        if (cached != null) return cached.throwsList();
        if (SNOW_COVER.size() > 64) SNOW_COVER.clear();
        java.util.Random r = new java.util.Random(seed * 31L + 7);
        java.util.List<int[]> out = new java.util.ArrayList<>();
        for (int[] th : base) {
            int[] c = th.clone();
            boolean inRun = c[0] >= RUN_START - 2 && c[0] < RUN_END;
            if (inRun && c[1] == coverWho) continue;                       // бежит — не до бросков
            if (c[1] != coverWho && c[0] >= RUN_START - 2) {
                if (inRun || r.nextFloat() < 0.55F) c[2] = 1;              // мимо / в стену
            }
            out.add(c);
        }
        int[][] arr = out.toArray(new int[0][]);
        SNOW_COVER.put(key, new SnowPlan(snowPlan(seed).tm(), arr));
        return arr;
    }

    private static final java.util.Map<Integer, SnowPlan> SNOW_COVER = new java.util.HashMap<>();

    /** Перезарядка: после своего броска, если до следующего есть время, — наклониться и слепить снежок. */
    public static double[][] snowScoops(int[][] plan, int me) {
        java.util.List<double[]> out = new java.util.ArrayList<>();
        int prev = -1000;
        for (int[] th : plan) {
            if (th[1] != me) continue;
            if (prev > 0 && th[0] - prev >= 22) {
                double s = prev + 7, e = Math.min(th[0] - 11, s + 16);
                if (e - s >= 7) out.add(new double[]{s, e});
            }
            prev = th[0];
        }
        return out.toArray(new double[0][]);
    }

    /** Когда спрятавшийся выглядывает из-за укрытия (своё у каждой перестрелки). */
    public static double[][] snowPeeks(int seed, int total) {
        java.util.Random r = new java.util.Random(seed * 31L + 99);
        java.util.List<double[]> out = new java.util.ArrayList<>();
        int t = RUN_END + 10 + r.nextInt(15);
        while (t < total - 24) {
            out.add(new double[]{t, t + 8 + r.nextInt(7)});
            t += 18 + r.nextInt(22);
        }
        return out.toArray(new double[0][]);
    }

    /** Насколько (0..1) бегущий уже добежал до укрытия к тику t. */
    public static double runProgress(double t) {
        double s = Math.max(0.0, Math.min(1.0, (t - RUN_START) / (RUN_END - RUN_START)));
        return s * s * (3.0 - 2.0 * s);
    }

    /**
     * «На себя»: длина 8–12 с (по seed), момент «съел/выпил», отрыжка, укусы/глотки и вариант камеры (0–2).
     */
    public record SelfPlan(Timing tm, int consume, int burp, int[] bites, int camVariant) {}
    private static final java.util.Map<Integer, SelfPlan> SELF_PLANS = new java.util.HashMap<>();

    public static synchronized SelfPlan selfPlan(int seed) {
        SelfPlan p = SELF_PLANS.get(seed);
        if (p != null) return p;
        if (SELF_PLANS.size() > 64) SELF_PLANS.clear();
        java.util.Random r = new java.util.Random(seed * 17L + 3);
        int total = 160 + r.nextInt(81);
        int shot2End = total - 8, fadeOut = shot2End - 10;
        int len = shot2End - 12;
        int consume = 12 + (int) (len * 0.42);
        int burp = consume + 14 + r.nextInt(8);
        int[] bites = new int[4];
        for (int i = 0; i < 4; i++) bites[i] = 20 + (consume - 26) * i / 3;
        p = new SelfPlan(new Timing(12, consume, fadeOut, shot2End, total), consume, burp, bites, r.nextInt(3));
        SELF_PLANS.put(seed, p);
        return p;
    }

    public static final double SELF_WATCH_RADIUS = 8.0;  // кто ближе — тоже смотрит катсцену

    /** Тайминги конкретной сцены (у перестрелки и «на себя» зависят от seed). */
    public static Timing timing(KissVariant v, int seed) {
        if (v == KissVariant.SNOW) return snowPlan(seed).tm();
        if (v.isSelf()) return selfPlan(seed).tm();
        Timing base = of(v);
        int c = celebration(v, seed);
        if (c == 0) return base;
        // юбилей 50/100: после основной сцены — «праздник» (камера отлетает к салюту и возвращается)
        return new Timing(base.shot1Start(), base.switchAt(), base.fadeOutStart() + c, base.shot2End() + c, base.total() + c);
    }

    // ---------- кровать: сцена зашита в seed (бит 8): 0 — лёжа рядом, 1 — один лежит, второй сидит сверху ----------
    public static int bedScene(int seed) { return (seed >>> 8) & 1; }
    public static int withBedScene(int seed, int scene) { return (seed & ~(1 << 8)) | ((scene & 1) << 8); }
    /** «Сверху»: сначала сидит и смотрит, с этого тика наклоняется к лицу (за STRADDLE_LEAN_LEN тиков). */
    public static final int STRADDLE_LEAN_AT = SHOT1_START + 36, STRADDLE_LEAN_LEN = 24;
    /** «Сверху»: сидящий — над бёдрами лежащего (на столько блоков от его головы к ногам) и ниже на столько. */
    public static final double STRADDLE_BACK = 0.77, STRADDLE_DROP = 0.45;

    // ---------- счётчик поцелуев: юбилей зашит в seed (биты 27–29), чтобы тайминги совпадали везде ----------
    /** 0 — обычный, 1 — каждый 5-й, 2 — каждый 10-й, 3 — каждый 50-й, 4 — каждый 100-й. */
    public static int tierOf(int seed) { return (seed >>> 27) & 7; }
    public static int withTier(int seed, int tier) { return (seed & ~(7 << 27)) | ((tier & 7) << 27); }
    public static int tierFor(int count) {
        return count % 100 == 0 ? 4 : count % 50 == 0 ? 3 : count % 10 == 0 ? 2 : count % 5 == 0 ? 1 : 0;
    }
    public static boolean isKiss(KissVariant v) { return !v.isAction() && !v.isSelf(); }
    public static final int CEL_50 = 150, CEL_100 = 180;      // длина «праздника», тики
    /** Сколько тиков праздника после основной сцены (0 — без него). */
    public static int celebration(KissVariant v, int seed) {
        if (!isKiss(v)) return 0;
        int t = tierOf(seed);
        return t == 4 ? CEL_100 : t == 3 ? CEL_50 : 0;
    }
    /** Где начинается праздник (конец обычной сцены). */
    public static int celebrationStart(KissVariant v) { return of(v).shot2End(); }
    /** Радиус, в котором другие игроки получают число и праздник. */
    public static double milestoneRadius(int tier) { return tier >= 4 ? 128 : tier == 3 ? 96 : 48; }
    public static final int SNOW_HIT_DELAY = 8;   // = SnowFlight.FLIGHT — снежок летит 8 тиков
    public static final int SNOW_LAYER_RADIUS = 4;       // радиус снежного покрова
    public static final Timing FOOD_JOY = new Timing(12, 46, 140, 150, 158);  // ≈ 8 с; 46 — схватил еду
    public static final Timing FOOD_FEED = new Timing(12, 46, 234, 244, 252); // ≈ 12.6 с; сидят ≈ 8.5 с
    public static final Timing FOOD_HAND = new Timing(12, 60, 142, 152, 160); // ≈ 8 с; 60 — забрал еду
    public static final Timing FOOD_BAD = new Timing(12, 34, 152, 162, 170);  // ≈ 8.5 с; 34 — взял
    /** «Фу!»: понюхал, скривился, выкинул, обиделся (отвернулся). */
    public static final int BAD_SNIFF = 42, BAD_GRIMACE = 50, BAD_THROW = 58, BAD_TURN = 66;
    /** Сцена «еда 2»: поцелуй, спиральный переход, смена сцены (сидят), укусы. */
    public static final int FEED_KISS = 52, FEED_SPIN = 64, FEED_CUT = 74;
    public static final int[] FEED_BITES = {96, 124, 152, 180, 208};
    public static final float SIT_DROP = 0.62F;         // насколько опускается модель, когда сидит на земле
    public static final float SIT_DROP_BACK = 0.50F;    // тот, кто сзади, сидит выше — его видно из-за плеча
    public static final float SIT_DROP_FRONT = 0.71F;   // тот, кто впереди, чуть «в земле» (≈35% толщины ноги) — кажется меньше
    public static final float SIT_FRONT = 0.50F;        // второй сидит на столько впереди первого
    /** Сцена «радость»: опорные моменты (тики). */
    public static final int JOY_SURPRISE = 22, JOY_STEP_IN = 34, JOY_STEP_BACK_END = 58,
            JOY_SPIN_END = 110, JOY_KISS = 122;
    public static final double FOOD_GAP = 0.70;         // еда, сцена 1: на 40% дальше (было 0.5)
    // вариант 1: каждый ракурс 56 + 35 тиков (+1.75 с вместо +2.5 с) ≈ 4.55 с
    public static final Timing ORBIT = new Timing(12, 12 + 91, 12 + 182 - 10, 12 + 182, 12 + 182 + 8);

    public static Timing of(KissVariant v) {
        return switch (v) {
            case PAT -> PAT;
            case FLOWER -> FLOWER;
            case FLOWER_KISS -> FLOWER_KISS;
            case GIVE -> GIVE;
            case SNOW -> SNOW;
            case FOOD_JOY -> FOOD_JOY;
            case FOOD_FEED -> FOOD_FEED;
            case FOOD_HAND -> FOOD_HAND;
            case FOOD_BAD -> FOOD_BAD;
            case ORBIT -> ORBIT;
            default -> KISS;
        };
    }

    public static final int PAT_COOLDOWN_TICKS = 400;   // действия по I: перезарядка 20 с у того, кто действует
    public static final int KISS_COOLDOWN_TICKS = 400;  // поцелуи: перезарядка 20 с у обоих
    public static final int AFTER_ACTION_BREATHER = 40; // после действия по I — 2 с передышки у обоих
    public static final double PAT_GAP = 0.43;          // поглаживание/подарок: половина расстояния (рука достаёт)
    public static final double SNOW_GAP = 1.2;          // снежок: стоят подальше
    public static final double HANDOVER_GAP = 0.60;     // передача (цветы, предмет, еда): на 40% дальше, чем было (0.43)

    /** Половина расстояния между участниками в начале сцены. */
    public static double gapFor(KissVariant v) {
        return switch (v) {
            case SNOW -> SNOW_GAP;
            case FOOD_JOY -> FOOD_GAP;
            case PAT -> PAT_GAP;
            case FLOWER, FLOWER_KISS, GIVE, FOOD_FEED, FOOD_HAND, FOOD_BAD -> HANDOVER_GAP;
            default -> FACE_GAP;
        };
    }

    public static final int SKIP_HOLD_TICKS = 20;       // оба держат Shift 1 секунду — пропуск
    public static final double MONSTER_RADIUS = 6.0;       // враждебные мобы ближе этого (по горизонтали) мешают начать
    public static final double MONSTER_HEIGHT = 4.0;       // ...и по вертикали
    public static final int RECENT_HURT_TICKS = 100;    // нельзя начать, если урон был за последние 5 секунд
    public static final int OFFER_TICKS = 200;    // приглашение живёт 10 секунд
    public static final double CONE_RANGE = 5.25;       // блоки (метры)
    public static final double CONE_HALF_ANGLE = 37.5;   // конус 75° целиком: по 37.5° от центра взгляда в любую сторону
    public static final double BED_RADIUS = 5.0;   // кровать ищем в этом радиусе
    public static final float BED_TOP_ROLL = 45.0F;  // вариант 3: верхний лежит на боку под таким углом
    public static final float BED_TOP_SHIFT = 0.20F; // ...сдвинут к нижнему на столько
    public static final float BED_TOP_LIFT = 0.12F;  // ...и приподнят (лежит на руке нижнего)
    public static final double FACE_GAP = 0.34;   // половина расстояния между игроками (лица чуть касаются)
    public static final float DIP_LEADER_BEND = 62.0F;   // вариант 2: насколько ведущий наклоняется вперёд
    public static final float DIP_RECEIVER_BEND = 78.0F; // вариант 2: насколько принявший отклоняется назад (почти горизонтально)
    public static final float DIP_KISS_REACH = 0.90F;    // вариант 2: где встречаются рты — столько блоков от ног ведущего
    public static final float DIP_KISS_HEIGHT = 1.05F;   // вариант 2: и на какой высоте
    public static final float DIP_RECEIVER_SHIFT = 0.09F; // вариант 2: бёдра принявшего — дальше от ног ведущего на столько
    public static final float DIP_RECEIVER_LIFT = -0.13F; // вариант 2: и ниже обычного на столько (лежит под ведущим)
}
