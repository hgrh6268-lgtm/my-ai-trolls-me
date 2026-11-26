package cn.mcai.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** 面板上的“立即裁决”，方便测试冻结与三候选流程。 */
public record TriggerEventPayload() implements CustomPacketPayload {
    public static final TriggerEventPayload INSTANCE = new TriggerEventPayload();
    public static final Type<TriggerEventPayload> TYPE = new Type<>(McAiNetworking.id("trigger_event"));
    public static final StreamCodec<FriendlyByteBuf, TriggerEventPayload> STREAM_CODEC = StreamCodec.unit(INSTANCE);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
