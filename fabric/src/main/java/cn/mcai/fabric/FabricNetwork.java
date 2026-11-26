package cn.mcai.fabric;

import cn.mcai.platform.NetworkRegistrar;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * 服务端侧的网络注册（main 源集，不能引用客户端 API）。
 *
 * <p>{@code main} 入口在客户端上也会执行，所以这里登记的 C2S 处理器
 * 在单人游戏里同样有效；S2C 只登记类型，处理器交给
 * {@code FabricClientNetwork} 在 client 入口里绑。</p>
 */
public final class FabricNetwork implements NetworkRegistrar {

    @Override
    public <T extends CustomPacketPayload> void c2s(CustomPacketPayload.Type<T> type,
                                                    StreamCodec<? super FriendlyByteBuf, T> codec,
                                                    ServerPayloadHandler<T> handler) {
        PayloadTypeRegistry.playC2S().register(type, NetworkRegistrar.cast(codec));
        ServerPlayNetworking.registerGlobalReceiver(type, (payload, context) ->
                context.server().execute(() -> handler.handle(payload, context.player())));
    }

    @Override
    public <T extends CustomPacketPayload> void s2c(CustomPacketPayload.Type<T> type,
                                                    StreamCodec<? super FriendlyByteBuf, T> codec) {
        PayloadTypeRegistry.playS2C().register(type, NetworkRegistrar.cast(codec));
    }

    @Override
    public <T extends CustomPacketPayload> void onS2C(CustomPacketPayload.Type<T> type,
                                                      ClientPayloadHandler<T> handler) {
        // 客户端处理器由 FabricClientNetwork 绑，这里什么都不做
    }
}
