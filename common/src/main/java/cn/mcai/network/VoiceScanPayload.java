package cn.mcai.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * 客户端 → 服务端：用户选定了一个音色目录，请扫描这个目录。
 *
 * <p>只有玩家自己点了「扫描」才会发这个包——服务端不会主动去猜任何路径。
 * 扫描结果写进配置并回推 {@link ConfigSyncPayload}，面板带着新音色列表重开。</p>
 */
public record VoiceScanPayload(String path) implements CustomPacketPayload {
    public static final int MAX_PATH = 240;

    public static final Type<VoiceScanPayload> TYPE = new Type<>(McAiNetworking.id("voice_scan"));
    public static final StreamCodec<FriendlyByteBuf, VoiceScanPayload> STREAM_CODEC =
            StreamCodec.of(
                    (buffer, payload) -> buffer.writeUtf(payload.path() == null ? "" : payload.path(),
                            MAX_PATH),
                    buffer -> new VoiceScanPayload(buffer.readUtf(MAX_PATH))
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
