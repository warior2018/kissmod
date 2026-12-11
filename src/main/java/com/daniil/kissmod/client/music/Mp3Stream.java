package com.daniil.kissmod.client.music;

import javazoom.jl.decoder.Bitstream;
import javazoom.jl.decoder.Decoder;
import javazoom.jl.decoder.Header;
import javazoom.jl.decoder.SampleBuffer;
import net.minecraft.client.sounds.AudioStream;
import org.lwjgl.BufferUtils;

import javax.sound.sampled.AudioFormat;
import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * mp3 → звук Minecraft (через декодер JLayer). Сводим в моно — только моно-звук затухает с расстоянием
 * и слышен «от проигрывателя». Можно начать не с начала (skipMs) — чтобы подошедшие позже слышали то же место.
 */
public class Mp3Stream implements AudioStream {
    private final InputStream in;
    private final Bitstream bits;
    private final Decoder decoder = new Decoder();
    private final AudioFormat format;
    private Header pending;     // заголовок кадра, который уже прочитали, но ещё не декодировали
    private boolean ended;

    public Mp3Stream(Path file, long skipMs) throws IOException {
        this.in = new BufferedInputStream(Files.newInputStream(file), 64 * 1024);
        this.bits = new Bitstream(in);
        try {
            Header h = bits.readFrame();
            if (h == null) throw new IOException("пустой mp3");
            this.format = new AudioFormat(h.frequency(), 16, 1, true, false);
            // пропускаем начало, не декодируя (быстро)
            double ms = 0;
            while (h != null && ms + h.ms_per_frame() < skipMs) {
                ms += h.ms_per_frame();
                bits.closeFrame();
                h = bits.readFrame();
            }
            pending = h;
            if (h == null) ended = true;
        } catch (Exception e) {
            close();
            throw new IOException("не удалось открыть mp3", e);
        }
    }

    @Override
    public AudioFormat getFormat() {
        return format;
    }

    @Override
    public ByteBuffer read(int size) throws IOException {
        ByteBuffer out = BufferUtils.createByteBuffer(size);
        try {
            while (!ended && out.remaining() >= 2 * 1152 * 2) {
                Header h = pending != null ? pending : bits.readFrame();
                pending = null;
                if (h == null) { ended = true; break; }
                SampleBuffer sb = (SampleBuffer) decoder.decodeFrame(h, bits);
                short[] buf = sb.getBuffer();
                int len = sb.getBufferLength();
                int ch = Math.max(1, decoder.getOutputChannels());
                for (int i = 0; i + ch - 1 < len && out.remaining() >= 2; i += ch) {
                    int sum = 0;
                    for (int c = 0; c < ch; c++) sum += buf[i + c];
                    short mono = (short) (sum / ch);
                    out.put((byte) (mono & 0xFF));
                    out.put((byte) ((mono >> 8) & 0xFF));
                }
                bits.closeFrame();
            }
        } catch (Exception e) {
            ended = true; // битый кадр — просто заканчиваем
        }
        out.flip();
        return out;
    }

    @Override
    public void close() {
        try { bits.close(); } catch (Exception ignored) { }
        try { in.close(); } catch (Exception ignored) { }
    }

    /** Длительность mp3 в секундах (по заголовкам кадров, без декодирования). */
    public static int seconds(byte[] data) {
        try {
            Bitstream b = new Bitstream(new java.io.ByteArrayInputStream(data));
            double ms = 0;
            Header h;
            while ((h = b.readFrame()) != null) {
                ms += h.ms_per_frame();
                b.closeFrame();
            }
            b.close();
            return (int) Math.round(ms / 1000.0);
        } catch (Exception e) {
            return 0;
        }
    }
}
