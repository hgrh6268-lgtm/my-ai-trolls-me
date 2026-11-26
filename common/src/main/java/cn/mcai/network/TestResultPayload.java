package cn.mcai.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** 测试连接的结果。 */
public record TestResultPayload(boolean ok, String message, long latencyMs) implements CustomPacketPayload {
    public static final int MAX_MESSAGE = 300;

    public static final Type<TestResultPayload> TYPE = new Type<>(McAiNetworking.id("test_result"));
    public static final StreamCodec<FriendlyByteBuf, TestResultPayload> STREAM_CODEC = StreamCodec.of(
            (buffer, payload) -> {
                buffer.writeBoolean(payload.ok());
                buffer.writeUtf(payload.message() == null ? "" : payload.message(), MAX_MESSAGE);
                buffer.writeVarLong(payload.latencyMs());
            },
            buffer -> new TestResultPayload(
                    buffer.readBoolean(),
                    buffer.readUtf(MAX_MESSAGE),
                    buffer.readVarLong()
            )
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
