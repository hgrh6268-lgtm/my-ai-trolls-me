package cn.mcai.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * 一段 AI 语音。{@code pcm} 是 16 kHz 单声道 16-bit PCM 的 GZIP 压缩结果，
 * 客户端解压后直接交给声卡播放。
 */
public record TtsAudioPayload(String text, byte[] pcm, int sampleRate, int durationMs,
                              int volumePercent)
        implements CustomPacketPayload {
    public static final int MAX_TEXT = 200;
    public static final int MAX_BYTES = 900_000;

    public static final Type<TtsAudioPayload> TYPE = new Type<>(McAiNetworking.id("tts_audio"));
    public static final StreamCodec<FriendlyByteBuf, TtsAudioPayload> STREAM_CODEC = StreamCodec.of(
            (buffer, payload) -> {
                buffer.writeUtf(payload.text() == null ? "" : payload.text(), MAX_TEXT);
                byte[] data = payload.pcm() == null ? new byte[0] : payload.pcm();
                buffer.writeVarInt(data.length);
                buffer.writeBytes(data);
                buffer.writeVarInt(payload.sampleRate());
                buffer.writeVarInt(payload.durationMs());
                buffer.writeByte(Math.max(0, Math.min(100, payload.volumePercent())));
            },
            buffer -> {
                String text = buffer.readUtf(MAX_TEXT);
                int length = Math.min(buffer.readVarInt(), MAX_BYTES);
                byte[] data = new byte[length];
                buffer.readBytes(data);
                int rate = buffer.readVarInt();
                int duration = buffer.readVarInt();
                int volume = buffer.readUnsignedByte();
                return new TtsAudioPayload(text, data, rate, duration, volume);
            }
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
