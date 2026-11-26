package cn.mcai.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** 客户端 → 服务端：面板上编辑后的配置（JSON，结构与 EditableConfig 一致）。 */
public record ConfigUpdatePayload(String json) implements CustomPacketPayload {

    public static final Type<ConfigUpdatePayload> TYPE = new Type<>(McAiNetworking.id("config_update"));
    public static final StreamCodec<FriendlyByteBuf, ConfigUpdatePayload> STREAM_CODEC = StreamCodec.of(
            (buffer, payload) -> buffer.writeUtf(payload.json() == null ? "" : payload.json(),
                    ConfigSyncPayload.MAX_JSON_LENGTH),
            buffer -> new ConfigUpdatePayload(buffer.readUtf(ConfigSyncPayload.MAX_JSON_LENGTH))
    );

    public ConfigUpdatePayload {
        json = json == null ? "" : json;
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
