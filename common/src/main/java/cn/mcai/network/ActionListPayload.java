package cn.mcai.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** 服务端 → 客户端：指令库完整清单（JSON 数组）与数量统计。 */
public record ActionListPayload(String json, int total, int enabled)
        implements CustomPacketPayload {
    public static final int MAX_JSON = 200_000;

    public static final Type<ActionListPayload> TYPE =
            new Type<>(McAiNetworking.id("action_list"));
    public static final StreamCodec<FriendlyByteBuf, ActionListPayload> STREAM_CODEC =
            StreamCodec.of(
                    (buffer, payload) -> {
                        buffer.writeUtf(payload.json() == null ? "[]" : payload.json(), MAX_JSON);
                        buffer.writeVarInt(payload.total());
                        buffer.writeVarInt(payload.enabled());
                    },
                    buffer -> new ActionListPayload(buffer.readUtf(MAX_JSON),
                            buffer.readVarInt(), buffer.readVarInt())
            );

    public ActionListPayload {
        json = json == null ? "[]" : json;
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
