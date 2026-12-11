package com.daniil.kissmod.mixin;

import com.daniil.kissmod.client.ClientKissState;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Подсветка (свечение) игроков, попавших в конус, пока зажат режим прицела. */
@Mixin(Minecraft.class)
public class MinecraftMixin {
    @Inject(method = "shouldEntityAppearGlowing", at = @At("HEAD"), cancellable = true)
    private void kissmod$coneGlow(Entity entity, CallbackInfoReturnable<Boolean> cir) {
        boolean kissGlow = ClientKissState.targeting && ClientKissState.coneTargets.contains(entity.getId());
        boolean patGlow = ClientKissState.patTargeting && ClientKissState.patTarget == entity.getId();
        if (kissGlow || patGlow) {
            cir.setReturnValue(true);
        }
    }
}
