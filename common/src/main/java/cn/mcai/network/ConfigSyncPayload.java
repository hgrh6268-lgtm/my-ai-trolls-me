package cn.mcai.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import java.util.ArrayList;
import java.util.List;

/**
 * 服务端 → 客户端：面板配置（JSON，便于以后加字段）+ 可切换音色列表。
 *
 * <p>JSON 里不含 API Key 原文，只通过 {@code hasApiKey} 告诉面板“已经配过了”。</p>
 */
public record ConfigSyncPayload(String json, List<String> voiceNames, boolean canEdit,
                                boolean hasApiKey, boolean hasTtsApiKey, String message)
        implements CustomPacketPayload {
    public static final int MAX_VOICES = 32;
    public static final int MAX_VOICE_NAME_LENGTH = 40;
    public static final int MAX_JSON_LENGTH = 12_000;
    public static final int MAX_MESSAGE_LENGTH = 200;

    public static final Type<ConfigSyncPayload> TYPE = new Type<>(McAiNetworking.id("config_sync"));
    public static final StreamCodec<FriendlyByteBuf, ConfigSyncPayload> STREAM_CODEC = StreamCodec.of(
            (buffer, payload) -> {
                buffer.writeUtf(payload.json() == null ? "" : payload.json(), MAX_JSON_LENGTH);
                List<String> names = payload.voiceNames() == null ? List.of() : payload.voiceNames();
                int size = Math.min(names.size(), MAX_VOICES);
                buffer.writeVarInt(size);
                for (int i = 0; i < size; i++) {
                    buffer.writeUtf(names.get(i), MAX_VOICE_NAME_LENGTH);
                }
                buffer.writeBoolean(payload.canEdit());
                buffer.writeBoolean(payload.hasApiKey());
                buffer.writeBoolean(payload.hasTtsApiKey());
                buffer.writeUtf(payload.message() == null ? "" : payload.message(),
                        MAX_MESSAGE_LENGTH);
            },
            buffer -> {
                String json = buffer.readUtf(MAX_JSON_LENGTH);
                int size = Math.min(buffer.readVarInt(), MAX_VOICES);
                List<String> names = new ArrayList<>(size);
                for (int i = 0; i < size; i++) {
                    names.add(buffer.readUtf(MAX_VOICE_NAME_LENGTH));
                }
                boolean canEdit = buffer.readBoolean();
                boolean hasApiKey = buffer.readBoolean();
                boolean hasTtsApiKey = buffer.readBoolean();
                String message = buffer.readUtf(MAX_MESSAGE_LENGTH);
                return new ConfigSyncPayload(json, names, canEdit, hasApiKey, hasTtsApiKey,
                        message);
            }
    );

    public ConfigSyncPayload {
        json = json == null ? "" : json;
        voiceNames = voiceNames == null ? List.of() : List.copyOf(voiceNames);
        message = message == null ? "" : message;
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
