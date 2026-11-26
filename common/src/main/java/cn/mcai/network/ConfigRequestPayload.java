package cn.mcai.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

public record ConfigRequestPayload() implements CustomPacketPayload {
    public static final ConfigRequestPayload INSTANCE = new ConfigRequestPayload();
    public static final Type<ConfigRequestPayload> TYPE = new Type<>(McAiNetworking.id("config_request"));
    public static final StreamCodec<FriendlyByteBuf, ConfigRequestPayload> STREAM_CODEC = StreamCodec.unit(INSTANCE);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
