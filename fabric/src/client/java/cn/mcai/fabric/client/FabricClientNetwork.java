package cn.mcai.fabric.client;

import cn.mcai.platform.NetworkRegistrar;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * 客户端侧的网络绑定（client 源集）。
 *
 * <p>类型已经在 main 入口里登记过（{@code FabricNetwork.s2c}），这里只绑处理器，
 * 否则 {@code PayloadTypeRegistry} 会因为重复注册抛异常。</p>
 */
public final class FabricClientNetwork implements NetworkRegistrar {

    @Override
    public <T extends CustomPacketPayload> void c2s(CustomPacketPayload.Type<T> type,
                                                    StreamCodec<? super FriendlyByteBuf, T> codec,
                                                    ServerPayloadHandler<T> handler) {
        // main 入口已经注册过 C2S 类型与处理器
    }

    @Override
    public <T extends CustomPacketPayload> void s2c(CustomPacketPayload.Type<T> type,
                                                    StreamCodec<? super FriendlyByteBuf, T> codec) {
        // main 入口已经登记过 S2C 类型
    }

    @Override
    public <T extends CustomPacketPayload> void onS2C(CustomPacketPayload.Type<T> type,
                                                      ClientPayloadHandler<T> handler) {
        ClientPlayNetworking.registerGlobalReceiver(type, (payload, context) ->
                context.client().execute(() -> handler.handle(payload, context.client())));
    }
}
