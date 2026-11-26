package cn.mcai.neoforge;

import cn.mcai.platform.NetworkRegistrar;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * NeoForge 的网络注册。
 *
 * <p>{@code PayloadRegistrar} 要求“类型 + 处理器”在 {@code RegisterPayloadHandlersEvent}
 * 里一次注册完，所以这里先把调用攒下来（客户端入口与服务端入口都会往里写），
 * 事件触发时再按类型各注册一次。这也是为什么 common 侧要把
 * “注册类型”和“绑处理器”分成两个方法。</p>
 */
public final class NeoNetwork implements NetworkRegistrar {
    private static final NeoNetwork INSTANCE = new NeoNetwork();

    private final Map<CustomPacketPayload.Type<?>, PendingC2S<?>> c2s = new LinkedHashMap<>();
    private final Map<CustomPacketPayload.Type<?>, PendingS2C<?>> s2c = new LinkedHashMap<>();

    private NeoNetwork() {
    }

    public static NeoNetwork get() {
        return INSTANCE;
    }

    @Override
    public <T extends CustomPacketPayload> void c2s(CustomPacketPayload.Type<T> type,
                                                    StreamCodec<? super FriendlyByteBuf, T> codec,
                                                    ServerPayloadHandler<T> handler) {
        c2s.put(type, new PendingC2S<>(codec, handler));
    }

    @Override
    public <T extends CustomPacketPayload> void s2c(CustomPacketPayload.Type<T> type,
                                                    StreamCodec<? super FriendlyByteBuf, T> codec) {
        s2c.put(type, new PendingS2C<>(codec, null));
    }

    @Override
    public <T extends CustomPacketPayload> void onS2C(CustomPacketPayload.Type<T> type,
                                                      ClientPayloadHandler<T> handler) {
        PendingS2C<T> pending = cast(s2c.get(type));
        if (pending != null) {
            s2c.put(type, new PendingS2C<>(pending.codec(), handler));
        }
    }

    /** 挂在 mod 事件总线上。 */
    public void onRegisterPayloads(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        for (Map.Entry<CustomPacketPayload.Type<?>, PendingC2S<?>> entry : c2s.entrySet()) {
            registerC2S(registrar, entry.getKey(), cast(entry.getValue()));
        }
        for (Map.Entry<CustomPacketPayload.Type<?>, PendingS2C<?>> entry : s2c.entrySet()) {
            registerS2C(registrar, entry.getKey(), cast(entry.getValue()));
        }
    }

    private static <T extends CustomPacketPayload> void registerC2S(
            PayloadRegistrar registrar, CustomPacketPayload.Type<T> type, PendingC2S<T> pending) {
        registrar.playToServer(type, castCodec(pending.codec()), (payload, context) ->
                context.enqueueWork(() -> pending.handler().handle(
                        payload, (net.minecraft.server.level.ServerPlayer) context.player())));
    }

    private static <T extends CustomPacketPayload> void registerS2C(
            PayloadRegistrar registrar, CustomPacketPayload.Type<T> type, PendingS2C<T> pending) {
        registrar.playToClient(type, castCodec(pending.codec()), (payload, context) -> {
            ClientPayloadHandler<T> handler = pending.handler();
            if (handler == null) {
                return;
            }
            context.enqueueWork(() -> handler.handle(payload, NeoClientAccess.client()));
        });
    }

    @SuppressWarnings("unchecked")
    private static <T extends CustomPacketPayload> PendingC2S<T> cast(PendingC2S<?> value) {
        return (PendingC2S<T>) value;
    }

    @SuppressWarnings("unchecked")
    private static <T extends CustomPacketPayload> PendingS2C<T> cast(PendingS2C<?> value) {
        return (PendingS2C<T>) value;
    }

    @SuppressWarnings("unchecked")
    private static <T extends CustomPacketPayload> StreamCodec<? super
            net.minecraft.network.RegistryFriendlyByteBuf, T> castCodec(
            StreamCodec<? super FriendlyByteBuf, T> codec) {
        return (StreamCodec<? super net.minecraft.network.RegistryFriendlyByteBuf, T>) codec;
    }

    private record PendingC2S<T extends CustomPacketPayload>(
            StreamCodec<? super FriendlyByteBuf, T> codec, ServerPayloadHandler<T> handler) {
    }

    private record PendingS2C<T extends CustomPacketPayload>(
            StreamCodec<? super FriendlyByteBuf, T> codec, ClientPayloadHandler<T> handler) {
    }
}
