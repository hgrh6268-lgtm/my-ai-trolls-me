package cn.mcai.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * 面板上的“测试连接”：用面板里当前填写的地址发一次极短的补全请求。
 *
 * @param endpoint      待测试的接口地址（尚未保存也可测试）
 * @param model         待测试的模型名
 * @param thinkingLevel {@link cn.mcai.ai.ThinkingLevel} 的序号
 * @param apiKey        待测试的 API Key（可为空）
 */
public record TestRequestPayload(String endpoint, String model, int thinkingLevel, String apiKey)
        implements CustomPacketPayload {
    public static final int MAX_ENDPOINT = 200;
    public static final int MAX_MODEL = 120;
    public static final int MAX_KEY = 200;

    public static final Type<TestRequestPayload> TYPE = new Type<>(McAiNetworking.id("test_request"));
    public static final StreamCodec<FriendlyByteBuf, TestRequestPayload> STREAM_CODEC = StreamCodec.of(
            (buffer, payload) -> {
                buffer.writeUtf(payload.endpoint() == null ? "" : payload.endpoint(), MAX_ENDPOINT);
                buffer.writeUtf(payload.model() == null ? "" : payload.model(), MAX_MODEL);
                buffer.writeVarInt(payload.thinkingLevel());
                buffer.writeUtf(payload.apiKey() == null ? "" : payload.apiKey(), MAX_KEY);
            },
            buffer -> new TestRequestPayload(buffer.readUtf(MAX_ENDPOINT),
                    buffer.readUtf(MAX_MODEL), buffer.readVarInt(), buffer.readUtf(MAX_KEY))
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
