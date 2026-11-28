package cn.mcai.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * 服务端推送的 AI 实时状态：读取中 / 思考中 / 写作中 / 空闲。
 *
 * @param phase          当前阶段
 * @param detail         一行说明，例如“模型正在生成裁决”
 * @param stateName      游戏侧状态，例如“冻结·求情第1轮”
 * @param secondsToEvent 距下一次裁决的秒数，负数表示未知
 * @param freezeRemaining 当前这段冻结还剩多少秒：负数 = 说不准（AI 思考没有固定时限），0 = 没在冻结
 * @param freezeTimer     玩家有没有在「表现」页打开“冻结倒计时”
 */
public record AiStatusPayload(AiPhase phase, String detail, String stateName, int secondsToEvent,
                              int freezeRemaining, boolean freezeTimer, String name)
        implements CustomPacketPayload {
    public static final int MAX_DETAIL = 160;
    public static final int MAX_STATE = 64;
    public static final int MAX_NAME = 24;

    public static final Type<AiStatusPayload> TYPE = new Type<>(McAiNetworking.id("ai_status"));
    public static final StreamCodec<FriendlyByteBuf, AiStatusPayload> STREAM_CODEC = StreamCodec.of(
            (buffer, payload) -> {
                buffer.writeEnum(payload.phase());
                buffer.writeUtf(payload.detail() == null ? "" : payload.detail(), MAX_DETAIL);
                buffer.writeUtf(payload.stateName() == null ? "" : payload.stateName(), MAX_STATE);
                buffer.writeVarInt(payload.secondsToEvent());
                buffer.writeVarInt(payload.freezeRemaining());
                buffer.writeBoolean(payload.freezeTimer());
                buffer.writeUtf(payload.name() == null ? "" : payload.name(), MAX_NAME);
            },
            buffer -> new AiStatusPayload(
                    buffer.readEnum(AiPhase.class),
                    buffer.readUtf(MAX_DETAIL),
                    buffer.readUtf(MAX_STATE),
                    buffer.readVarInt(),
                    buffer.readVarInt(),
                    buffer.readBoolean(),
                    buffer.readUtf(MAX_NAME)
            )
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
