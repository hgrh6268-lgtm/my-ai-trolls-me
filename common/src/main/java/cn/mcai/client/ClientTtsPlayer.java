package cn.mcai.client;

import cn.mcai.network.TtsAudioPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.SourceDataLine;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.concurrent.atomic.AtomicLong;
import java.util.zip.GZIPInputStream;

/**
 * 客户端语音播放：把服务端发来的 16 kHz 单声道 PCM 交给声卡。
 * 与 Minecraft 的声音系统相互独立，音量跟随“语音”滑块。
 */
public final class ClientTtsPlayer {
    private static final Logger LOGGER = LoggerFactory.getLogger("mcai-tts-client");
    private static final AtomicLong GENERATION = new AtomicLong();
    private static volatile SourceDataLine line;
    private static volatile boolean deviceWarned;
    private static volatile boolean playLogged;

    private ClientTtsPlayer() {
    }

    public static void play(TtsAudioPayload payload) {
        byte[] pcm = gunzip(payload.pcm());
        if (pcm.length < 2) {
            return;
        }
        stop();
        long generation = GENERATION.incrementAndGet();

        float volume = 1.0f;
        try {
            volume = Minecraft.getInstance().options.getSoundSourceVolume(SoundSource.VOICE);
        } catch (RuntimeException ignored) {
            volume = 1.0f;
        }
        if (volume <= 0.001f) {
            LOGGER.warn("游戏内“语音”音量滑块是 0，AI 语音被静音了");
            notifyOnce("AI 语音被静音了：设置里把“语音”音量调高。");
            return;
        }

        // 面板里的音量（0–100%）再乘一次，和游戏“语音”滑块是相乘关系
        float panel = Math.max(0f, Math.min(1f, payload.volumePercent() / 100f));
        float finalVolume = volume * panel;
        if (finalVolume <= 0.001f) {
            LOGGER.info("面板音量 {}% 与游戏语音音量 {} 相乘后接近 0，本条不播", payload.volumePercent(), volume);
            return;
        }
        final float appliedVolume = finalVolume;
        byte[] scaled = scale(pcm, finalVolume);
        AudioFormat format = new AudioFormat(payload.sampleRate(), 16, 1, true, false);
        Thread thread = new Thread(() -> {
            try (SourceDataLine dataLine = javax.sound.sampled.AudioSystem.getSourceDataLine(format)) {
                dataLine.open(format, 16384);
                dataLine.start();
                line = dataLine;
                if (!playLogged) {
                    playLogged = true;
                    LOGGER.info("AI 语音播放已就绪：{} Hz，{} ms，音量 {}（面板 {}%）",
                            payload.sampleRate(), payload.durationMs(), appliedVolume,
                            payload.volumePercent());
                }
                if (generation != GENERATION.get()) {
                    return;
                }
                dataLine.write(scaled, 0, scaled.length);
                dataLine.drain();
            } catch (Exception e) {
                if (!deviceWarned) {
                    deviceWarned = true;
                    LOGGER.warn("无法播放 AI 语音（{}）。请确认系统有可用的音频输出设备。",
                            e.getClass().getSimpleName());
                    notifyPlayer("AI 语音播放失败：" + e.getClass().getSimpleName()
                            + "，系统可能没有可用的音频输出设备。");
                }
            } finally {
                SourceDataLine current = line;
                if (current != null && generation == GENERATION.get()) {
                    line = null;
                }
            }
        }, "mcai-tts-play");
        thread.setDaemon(true);
        thread.start();
    }

    /** 只提示一次，免得每句话都刷屏。 */
    private static void notifyOnce(String text) {
        if (deviceWarned) {
            return;
        }
        deviceWarned = true;
        notifyPlayer(text);
    }

    /** 在客户端线程发一条本地聊天提示，让“没声音”有可见原因。 */
    private static void notifyPlayer(String text) {
        try {
            Minecraft client = Minecraft.getInstance();
            client.execute(() -> {
                if (client.player != null) {
                    client.player.displayClientMessage(Component.literal(text), false);
                }
            });
        } catch (RuntimeException ignored) {
            // 客户端还没建好时忽略
        }
    }

    public static void stop() {
        GENERATION.incrementAndGet();
        SourceDataLine current = line;
        line = null;
        if (current != null) {
            try {
                current.stop();
                current.flush();
                current.close();
            } catch (RuntimeException ignored) {
                // 关闭失败不影响后续播放
            }
        }
    }

    private static byte[] gunzip(byte[] data) {
        if (data == null || data.length == 0) {
            return new byte[0];
        }
        try (GZIPInputStream gzip = new GZIPInputStream(new ByteArrayInputStream(data));
             ByteArrayOutputStream out = new ByteArrayOutputStream(Math.max(64, data.length * 3))) {
            gzip.transferTo(out);
            return out.toByteArray();
        } catch (Exception e) {
            return new byte[0];
        }
    }

    private static byte[] scale(byte[] pcm, float volume) {
        if (volume >= 0.999f) {
            return pcm;
        }
        byte[] out = new byte[pcm.length];
        for (int i = 0; i + 1 < pcm.length; i += 2) {
            int sample = (short) ((pcm[i] & 0xFF) | (pcm[i + 1] << 8));
            int scaled = Math.max(-32768, Math.min(32767, Math.round(sample * volume)));
            out[i] = (byte) (scaled & 0xFF);
            out[i + 1] = (byte) ((scaled >> 8) & 0xFF);
        }
        return out;
    }
}
