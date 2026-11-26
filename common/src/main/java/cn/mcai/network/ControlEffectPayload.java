package cn.mcai.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

public record ControlEffectPayload(boolean reverse, int durationSeconds) implements CustomPacketPayload {
    public static final Type<ControlEffectPayload> TYPE = new Type<>(McAiNetworking.id("control_effect"));
    public static final StreamCodec<FriendlyByteBuf, ControlEffectPayload> STREAM_CODEC = StreamCodec.of(
            (buffer, payload) -> {
                buffer.writeBoolean(payload.reverse());
                buffer.writeVarInt(payload.durationSeconds());
            },
            buffer -> new ControlEffectPayload(buffer.readBoolean(), buffer.readVarInt())
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
