package com.daniil.kissmod.mixin;

import com.daniil.kissmod.client.ClientKissState;
import com.daniil.kissmod.client.Cutscene;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Во время катсцены ставим камеру туда, куда говорит Cutscene. */
@Mixin(Camera.class)
public abstract class CameraMixin {
    @Shadow private boolean detached;

    @Shadow protected abstract void setPosition(Vec3 pos);

    @Shadow protected abstract void setRotation(float yRot, float xRot);

    @Inject(method = "setup", at = @At("TAIL"))
    private void kissmod$cutsceneCamera(BlockGetter level, Entity entity, boolean isDetached, boolean thirdPersonReverse,
                                        float partialTick, CallbackInfo ci) {
        Cutscene cs = ClientKissState.cutscene;
        Minecraft mc = Minecraft.getInstance();
        if (cs == null && ClientKissState.anyCone() && mc.level != null && entity != null) {
            // режим конуса: камера за правым плечом, как в Deadlock — видно себя и свет сбоку
            ClientKissState.currentShot = null;
            Vec3 pos = ClientKissState.shoulderCamera(entity, partialTick);
            this.detached = true;
            this.setPosition(pos);
            return;
        }
        if (cs == null || mc.level == null) {
            ClientKissState.currentShot = null;
            return;
        }
        Cutscene.Shot shot = cs.computeShot(partialTick, mc.level, entity);
        ClientKissState.currentShot = shot;
        if (shot == null) return;
        this.detached = true; // чтобы было видно своего персонажа
        this.setRotation(shot.yaw(), shot.pitch());
        this.setPosition(shot.pos());
    }
}
