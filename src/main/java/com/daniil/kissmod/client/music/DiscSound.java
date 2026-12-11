package com.daniil.kissmod.client.music;

import com.daniil.kissmod.KissMod;
import net.minecraft.Util;
import net.minecraft.client.resources.sounds.AbstractSoundInstance;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.AudioStream;
import net.minecraft.client.sounds.SoundBufferLibrary;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundSource;

import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/** Звук своей пластинки: играет mp3 из кэша, из точки проигрывателя, громкость — ползунок «Музыкальные диски». */
public class DiscSound extends AbstractSoundInstance {
    private final Path file;
    private final long skipMs;

    public DiscSound(Path file, BlockPos pos, long skipMs) {
        super(KissMod.DISC_STREAM.get(), SoundSource.RECORDS, SoundInstance.createUnseededRandom());
        this.file = file;
        this.skipMs = skipMs;
        this.x = pos.getX() + 0.5;
        this.y = pos.getY() + 0.5;
        this.z = pos.getZ() + 0.5;
        this.volume = 4.0F;                           // как у обычных пластинок: слышно далеко
        this.attenuation = SoundInstance.Attenuation.LINEAR;
    }

    @Override
    public CompletableFuture<AudioStream> getStream(SoundBufferLibrary lib, Sound sound, boolean looping) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                return new Mp3Stream(file, skipMs);
            } catch (Exception e) {
                throw new CompletionException(e);
            }
        }, Util.backgroundExecutor());
    }
}
