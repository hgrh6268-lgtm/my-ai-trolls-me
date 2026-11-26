package cn.mcai.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** 面板上的“测试语音”：让服务端合成一句话并只发给请求者。 */
public record TtsTestPayload() implements CustomPacketPayload {
    public static final TtsTestPayload INSTANCE = new TtsTestPayload();
    public static final Type<TtsTestPayload> TYPE = new Type<>(McAiNetworking.id("tts_test"));
    public static final StreamCodec<FriendlyByteBuf, TtsTestPayload> STREAM_CODEC = StreamCodec.unit(INSTANCE);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
