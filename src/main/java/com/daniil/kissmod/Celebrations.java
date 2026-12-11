package com.daniil.kissmod;

import com.daniil.kissmod.net.KissMilestonePayload;
import it.unimi.dsi.fastutil.ints.IntList;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.ChatFormatting;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.projectile.FireworkRocketEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.FireworkExplosion;
import net.minecraft.world.item.component.Fireworks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.*;

/**
 * Юбилейные поцелуи (счёт пары из KissCounts):
 * каждый 5-й — больше сердечек; 10-й — 2–3 салюта на заднем плане и число над парой;
 * 50-й — много салютов, камера отлетает (Cutscene.celebrationShot), большое число;
 * 100-й — ещё больше салютов и сердечек, сердечки прямо во взрывах.
 */
public final class Celebrations {
    private Celebrations() {}

    private static final int[] PINKS = {0xFF5DA2, 0xFF1F4B, 0xFFB3D9, 0xFFFFFF, 0xE040FB};

    private static final class Party {
        ServerLevel level;
        Vec3 mid;
        int tier, ticks, celStart;
        final List<Integer> launches = new ArrayList<>();       // в какие тики пускать ракеты
        final List<int[]> hearts = new ArrayList<>();           // {тик, сколько}
        final Map<FireworkRocketEntity, Vec3> rockets = new HashMap<>(); // для сердечек во взрывах
        int end;
    }

    private static final List<Party> PARTIES = new ArrayList<>();

    /** Вызывается при старте поцелуя между игроками. count — номер этого поцелуя у пары. */
    public static void start(ServerLevel level, Vec3 mid, int count, KissVariant variant, int seed,
                             ServerPlayer a, ServerPlayer b) {
        int tier = KissTimeline.tierOf(seed);
        Component no = Component.literal("❤ ").withStyle(ChatFormatting.RED)
                .append(Component.translatable("kissmod.count.kiss_no", count).withStyle(ChatFormatting.LIGHT_PURPLE))
                .append(Component.literal(" ❤").withStyle(ChatFormatting.RED));
        a.displayClientMessage(no, true);
        b.displayClientMessage(no, true);
        if (tier == 0) return;

        KissTimeline.Timing tm = KissTimeline.timing(variant, seed);
        Party p = new Party();
        p.level = level;
        p.mid = mid;
        p.tier = tier;
        p.celStart = KissTimeline.celebrationStart(variant);
        p.end = tm.total() + 60;
        RandomSource r = level.getRandom();

        // сердечки вокруг пары
        int heartsEach = tier >= 4 ? 16 : tier == 3 ? 12 : 8;
        int last = tier >= 3 ? p.celStart + KissTimeline.celebration(variant, seed) : tm.fadeOutStart();
        for (int t = 30; t < last; t += tier >= 3 ? 20 : 30) p.hearts.add(new int[]{t, heartsEach});

        // салюты
        if (tier == 2) {
            int n = 2 + r.nextInt(2);
            for (int i = 0; i < n; i++) p.launches.add(50 + i * 20 + r.nextInt(8));
        } else if (tier >= 3) {
            int n = tier >= 4 ? 18 : 10, from = p.celStart - 20, span = tier >= 4 ? 100 : 70;
            for (int i = 0; i < n; i++) p.launches.add(from + span * i / n + r.nextInt(4));
            p.launches.add(60);
            p.launches.add(95);
        }
        PARTIES.add(p);

        // число над парой — всем рядом (на 50/100 — дальше)
        if (tier >= 2) {
            int show = tier >= 3 ? 30 : 45, until = tier >= 3 ? tm.total() : Math.min(tm.fadeOutStart(), show + 130);
            KissMilestonePayload pay = new KissMilestonePayload(count, tier, mid.x, mid.y, mid.z, show, until);
            double rad = KissTimeline.milestoneRadius(tier);
            for (ServerPlayer pl : level.players()) {
                if (pl.position().distanceToSqr(mid) <= rad * rad) PacketDistributor.sendToPlayer(pl, pay);
            }
        }
    }

    public static void tick() {
        Iterator<Party> it = PARTIES.iterator();
        while (it.hasNext()) {
            Party p = it.next();
            p.ticks++;
            int t = p.ticks;
            for (int[] h : p.hearts) {
                if (h[0] == t) p.level.sendParticles(ParticleTypes.HEART, p.mid.x, p.mid.y + 2.1, p.mid.z, h[1], 0.9, 0.5, 0.9, 0.0);
            }
            for (int l : p.launches) if (l == t) launch(p);
            // 100-й: сердечки прямо во взрывах
            Iterator<Map.Entry<FireworkRocketEntity, Vec3>> rit = p.rockets.entrySet().iterator();
            while (rit.hasNext()) {
                Map.Entry<FireworkRocketEntity, Vec3> e = rit.next();
                FireworkRocketEntity rocket = e.getKey();
                if (rocket.isRemoved()) {
                    Vec3 at = e.getValue();
                    p.level.sendParticles(ParticleTypes.HEART, at.x, at.y, at.z, 14, 1.6, 1.6, 1.6, 0.0);
                    rit.remove();
                } else {
                    e.setValue(rocket.position());
                }
            }
            if (t > p.end) it.remove();
        }
    }

    private static void launch(Party p) {
        RandomSource r = p.level.getRandom();
        double ang = r.nextDouble() * Math.PI * 2;
        double dist = 7 + r.nextDouble() * (p.tier >= 3 ? 7 : 3);
        double x = p.mid.x + Math.cos(ang) * dist, z = p.mid.z + Math.sin(ang) * dist;
        BlockPos top = p.level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, BlockPos.containing(x, p.mid.y, z));
        double y = Math.max(top.getY(), p.mid.y);

        FireworkExplosion.Shape[] shapes = p.tier >= 3
                ? new FireworkExplosion.Shape[]{FireworkExplosion.Shape.LARGE_BALL, FireworkExplosion.Shape.STAR, FireworkExplosion.Shape.BURST, FireworkExplosion.Shape.SMALL_BALL}
                : new FireworkExplosion.Shape[]{FireworkExplosion.Shape.SMALL_BALL, FireworkExplosion.Shape.STAR};
        int c1 = PINKS[r.nextInt(PINKS.length)], c2 = PINKS[r.nextInt(PINKS.length)];
        FireworkExplosion ex = new FireworkExplosion(shapes[r.nextInt(shapes.length)], IntList.of(c1, c2),
                IntList.of(0xFFFFFF), r.nextBoolean(), p.tier >= 3 && r.nextBoolean());
        ItemStack stack = new ItemStack(Items.FIREWORK_ROCKET);
        stack.set(DataComponents.FIREWORKS, new Fireworks(1 + r.nextInt(2), List.of(ex)));
        FireworkRocketEntity rocket = new FireworkRocketEntity(p.level, x, y + 0.2, z, stack);
        p.level.addFreshEntity(rocket);
        if (p.tier >= 4) p.rockets.put(rocket, rocket.position());
    }
}
