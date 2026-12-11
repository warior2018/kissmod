package com.daniil.kissmod.client;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.*;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.util.Mth;

/**
 * Пузырёк отрыжки: та же текстура, что у пузырей под водой, но живёт в воздухе.
 * Вылетает изо рта, тормозит, покачиваясь всплывает и в конце лопается (ванильный «хлоп»).
 */
public class BurpBubbleParticle extends TextureSheetParticle {
    private final float wobble;

    protected BurpBubbleParticle(ClientLevel level, double x, double y, double z,
                                 double vx, double vy, double vz, SpriteSet sprites) {
        super(level, x, y, z);
        this.setSize(0.02F, 0.02F);
        this.quadSize *= 0.5F + this.random.nextFloat() * 0.6F;
        this.xd = vx;
        this.yd = vy;
        this.zd = vz;
        this.lifetime = 18 + this.random.nextInt(22);
        this.hasPhysics = true;
        this.wobble = this.random.nextFloat() * Mth.TWO_PI;
        this.pickSprite(sprites);
    }

    @Override
    public void tick() {
        this.xo = this.x;
        this.yo = this.y;
        this.zo = this.z;
        if (this.age++ >= this.lifetime || this.onGround) {
            this.level.addParticle(ParticleTypes.BUBBLE_POP, this.x, this.y, this.z, 0.0, 0.0, 0.0);
            this.remove();
            return;
        }
        this.yd += 0.0025;                                    // всплывает
        this.xd += Mth.sin(this.age * 0.45F + this.wobble) * 0.0015;   // покачивается
        this.zd += Mth.cos(this.age * 0.38F + this.wobble) * 0.0015;
        this.move(this.xd, this.yd, this.zd);
        this.xd *= 0.88;
        this.yd *= 0.90;
        this.zd *= 0.88;
    }

    @Override
    public ParticleRenderType getRenderType() {
        return ParticleRenderType.PARTICLE_SHEET_OPAQUE;
    }

    public static class Provider implements ParticleProvider<SimpleParticleType> {
        private final SpriteSet sprites;

        public Provider(SpriteSet sprites) { this.sprites = sprites; }

        @Override
        public Particle createParticle(SimpleParticleType type, ClientLevel level, double x, double y, double z,
                                       double vx, double vy, double vz) {
            return new BurpBubbleParticle(level, x, y, z, vx, vy, vz, sprites);
        }
    }
}
