package cn.mcai.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * 人物预设清单（服务端 → 客户端）：{@code json} 是
 * {@code [{"name":…,"prompt":…,"builtin":true}]}。
 *
 * <p>{@code message} 带这次保存/删除的结果（成功或失败原因），客户端直接显示在面板状态行里——
 * 之前只往聊天栏发系统消息，面板一开就把消息挡在后面，玩家以为“点了没反应”。</p>
 */
public record PersonaListPayload(String json, int total, String message)
        implements CustomPacketPayload {
    public static final int MAX_JSON = 64_000;
    public static final int MAX_MESSAGE = 200;

    public static final Type<PersonaListPayload> TYPE =
            new Type<>(McAiNetworking.id("persona_list"));
    public static final StreamCodec<FriendlyByteBuf, PersonaListPayload> STREAM_CODEC =
            StreamCodec.of(
                    (buffer, payload) -> {
                        buffer.writeUtf(payload.json() == null ? "[]" : payload.json(), MAX_JSON);
                        buffer.writeVarInt(payload.total());
                        buffer.writeUtf(payload.message() == null ? "" : payload.message(),
                                MAX_MESSAGE);
                    },
                    buffer -> new PersonaListPayload(buffer.readUtf(MAX_JSON), buffer.readVarInt(),
                            buffer.readUtf(MAX_MESSAGE))
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
