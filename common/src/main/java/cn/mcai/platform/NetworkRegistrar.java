package cn.mcai.platform;

import net.minecraft.client.Minecraft;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;

/**
 * 自定义网络包的注册。
 *
 * <p>三个方法对应三种用途，故意分开：</p>
 * <ul>
 *   <li>{@link #c2s}：服务端注册“客户端发来的包”+ 处理器；</li>
 *   <li>{@link #s2c}：两端都登记“服务端要发的包”，但不管谁来收；</li>
 *   <li>{@link #onS2C}：客户端绑处理器（类型已经由 {@link #s2c} 登记过）。</li>
 * </ul>
 *
 * <p>分开的原因是：Fabric 的客户端会同时跑 main 与 client 两个入口，
 * 如果两边都“注册类型 + 绑处理器”，类型会被注册两次直接抛异常；
 * 而 NeoForge 的 {@code PayloadRegistrar} 又要求类型与处理器一次注册完，
 * 所以它把这些调用先攒着，等 {@code RegisterPayloadHandlersEvent} 时再合并落地。</p>
 */
public interface NetworkRegistrar {

    /** 客户端 → 服务端：注册类型并绑定处理器（只在服务端有意义）。 */
    <T extends CustomPacketPayload> void c2s(CustomPacketPayload.Type<T> type,
                                            StreamCodec<? super FriendlyByteBuf, T> codec,
                                            ServerPayloadHandler<T> handler);

    /** 服务端 → 客户端：只登记类型，两端都要调（否则发不出去）。 */
    <T extends CustomPacketPayload> void s2c(CustomPacketPayload.Type<T> type,
                                            StreamCodec<? super FriendlyByteBuf, T> codec);

    /** 服务端 → 客户端：客户端绑定处理器。 */
    <T extends CustomPacketPayload> void onS2C(CustomPacketPayload.Type<T> type,
                                              ClientPayloadHandler<T> handler);

    /** 处理器一定在主线程执行，调用方不用自己调度。 */
    @FunctionalInterface
    interface ServerPayloadHandler<T extends CustomPacketPayload> {
        void handle(T payload, ServerPlayer player);
    }

    @FunctionalInterface
    interface ClientPayloadHandler<T extends CustomPacketPayload> {
        void handle(T payload, Minecraft client);
    }

    /** 给实现类用：注册时需要的编解码器类型，在这里统一放宽。 */
    @SuppressWarnings("unchecked")
    static <T extends CustomPacketPayload> StreamCodec<FriendlyByteBuf, T> cast(
            StreamCodec<? super FriendlyByteBuf, T> codec) {
        return (StreamCodec<FriendlyByteBuf, T>) codec;
    }
}
