package com.daniil.kissmod.client;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.*;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * Мыльный пузырь от игрушки. Скорость 1.2 блока/с плавно падает до 0.5 блока/с, его сносит влево-вправо
 * и чуть вверх-вниз. Первые 1.5 с живёт точно, дальше шанс лопнуть каждый тик растёт; врезался — лопнул.
 * Переливается цветами. В среднем пролетает ~6 м, некоторые — до 10 м.
 */
public class SoapBubbleParticle extends TextureSheetParticle {
    private final Vec3 dir;        // куда летит (без сноса)
    private final Vec3 side;       // вбок от направления
    private float drift, rise;     // текущий снос вбок и вверх
    private final float hue0;

    protected SoapBubbleParticle(ClientLevel level, double x, double y, double z,
                                 double vx, double vy, double vz, SpriteSet sprites) {
        super(level, x, y, z);
        Vec3 v = new Vec3(vx, vy, vz);
        this.dir = v.lengthSqr() < 1.0E-6 ? new Vec3(0, 0, 1) : v.normalize();
        Vec3 s = new Vec3(-dir.z, 0, dir.x);
        this.side = s.lengthSqr() < 1.0E-6 ? new Vec3(1, 0, 0) : s.normalize();
        this.xd = vx; this.yd = vy; this.zd = vz;
        this.setSize(0.1F, 0.1F);
        this.quadSize = 0.07F + this.random.nextFloat() * 0.09F;
        this.lifetime = 400;
        this.hasPhysics = true;
        this.gravity = 0.0F;
        this.alpha = 0.85F;
        this.hue0 = this.random.nextFloat();
        this.pickSprite(sprites);
    }

    @Override
    public void tick() {
        this.xo = this.x; this.yo = this.y; this.zo = this.z;
        if (this.age++ >= this.lifetime || (this.age > 30 && this.random.nextFloat() < 0.00004F * (this.age - 30))) {
            pop();
            return;
        }
        // скорость: 0.06 → 0.025 блока за тик
        float speed = 0.025F + 0.035F * (float) Math.exp(-this.age / 40.0);
        this.drift = Mth.clamp(this.drift + (this.random.nextFloat() - 0.5F) * 0.004F, -0.014F, 0.014F);
        this.rise = Mth.clamp(this.rise * 0.9F + (this.random.nextFloat() - 0.5F) * 0.003F - 0.0002F, -0.01F, 0.01F);
        double wantX = dir.x * speed + side.x * drift;
        double wantY = dir.y * speed * 0.6 + rise;
        double wantZ = dir.z * speed + side.z * drift;
        this.move(wantX, wantY, wantZ);
        // врезался — лопнул
        if (Math.abs((this.x - this.xo) - wantX) > 1.0E-4 || Math.abs((this.y - this.yo) - wantY) > 1.0E-4
                || Math.abs((this.z - this.zo) - wantZ) > 1.0E-4) {
            pop();
            return;
        }
        // блик «бегает»: пузырь то ярче, то прозрачнее
        this.alpha = 0.78F + 0.17F * Mth.sin(this.age * 0.35F + this.hue0 * 6.0F);
        // переливается
        float h = (this.hue0 + this.age * 0.01F) % 1.0F;
        int rgb = Mth.hsvToRgb(h, 0.25F, 1.0F);
        this.rCol = ((rgb >> 16) & 255) / 255.0F;
        this.gCol = ((rgb >> 8) & 255) / 255.0F;
        this.bCol = (rgb & 255) / 255.0F;
    }

    private void pop() {
        this.level.addParticle(ParticleTypes.BUBBLE_POP, this.x, this.y, this.z, 0.0, 0.0, 0.0);
        this.level.playLocalSound(this.x, this.y, this.z, SoundEvents.BUBBLE_COLUMN_BUBBLE_POP, SoundSource.PLAYERS,
                0.12F, 1.8F + this.random.nextFloat() * 0.2F, false);
        this.remove();
    }

    @Override
    public ParticleRenderType getRenderType() { return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT; }

    public static class Provider implements ParticleProvider<SimpleParticleType> {
        private final SpriteSet sprites;
        public Provider(SpriteSet sprites) { this.sprites = sprites; }

        @Override
        public Particle createParticle(SimpleParticleType type, ClientLevel level, double x, double y, double z,
                                       double vx, double vy, double vz) {
            return new SoapBubbleParticle(level, x, y, z, vx, vy, vz, sprites);
        }
    }
}
