package com.daniil.kissmod.mixin;

import com.daniil.kissmod.music.KissMusic;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.item.JukeboxSong;
import net.minecraft.world.item.JukeboxSongPlayer;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Узнаём, когда проигрыватель начал и закончил играть, — чтобы запустить/остановить свой трек. */
@Mixin(JukeboxSongPlayer.class)
public abstract class JukeboxSongPlayerMixin {
    @Shadow @Final private BlockPos blockPos;

    @Inject(method = "play", at = @At("TAIL"))
    private void kissmod$onPlay(LevelAccessor level, Holder<JukeboxSong> song, CallbackInfo ci) {
        KissMusic.onJukeboxStart(level, blockPos);
    }

    @Inject(method = "stop", at = @At("HEAD"))
    private void kissmod$onStop(LevelAccessor level, BlockState state, CallbackInfo ci) {
        KissMusic.onJukeboxStop(level, blockPos);
    }
}
