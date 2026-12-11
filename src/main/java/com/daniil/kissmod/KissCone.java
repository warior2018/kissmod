package com.daniil.kissmod;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/** Проверка «попал ли игрок в конус взгляда». Используется и клиентом, и сервером. */
public final class KissCone {
    private KissCone() {}

    public static boolean inCone(LivingEntity viewer, Entity target, double range, double halfAngleDeg) {
        Vec3 eye = chest(viewer, 1.0F);
        Vec3 look = viewer.getViewVector(1.0F);
        double minCos = Math.cos(Math.toRadians(halfAngleDeg));
        // круглый (сферический) конус: угол между взглядом и направлением на голову цели —
        // одинаково строго и по горизонтали, и по вертикали
        Vec3 d = target.getEyePosition().subtract(eye);
        double len = d.length();
        if (len < 1.0E-4 || len > range) return false;
        return d.dot(look) / len >= minCos;
    }

    /** Откуда выходит конус: середина груди. */
    public static Vec3 chest(Entity e, float partialTick) {
        return e.getPosition(partialTick).add(0, e.getBbHeight() * 0.62, 0);
    }

    /** Можно ли целовать эту сущность: живой игрок (не наблюдатель) или KissBot. */
    public static boolean isKissable(Entity e) {
        if (e instanceof Player p) return p.isAlive() && !p.isSpectator();
        return e instanceof KissBot && e.isAlive();
    }

    /** Все, кто попал в конус взгляда viewer (и виден ему). */
    public static List<LivingEntity> findInCone(LivingEntity viewer, Level level, double range, double halfAngleDeg) {
        return level.getEntitiesOfClass(LivingEntity.class, viewer.getBoundingBox().inflate(range + 1),
                e -> e != viewer && isKissable(e) && inCone(viewer, e, range, halfAngleDeg) && viewer.hasLineOfSight(e));
    }
}
