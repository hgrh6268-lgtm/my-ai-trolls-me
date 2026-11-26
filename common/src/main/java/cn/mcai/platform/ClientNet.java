package cn.mcai.platform;

import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * 客户端发包的静态入口，界面代码直接用它，不用关心底下是哪个加载器。
 */
public final class ClientNet {
    private static volatile ClientHooks hooks;

    private ClientNet() {
    }

    public static void install(ClientHooks implementation) {
        hooks = implementation;
    }

    public static boolean ready() {
        return hooks != null;
    }

    public static void send(CustomPacketPayload payload) {
        ClientHooks current = hooks;
        if (current != null) {
            current.sendToServer(payload);
        }
    }

    public static boolean canSend(CustomPacketPayload.Type<?> type) {
        ClientHooks current = hooks;
        return current != null && current.canSendToServer(type);
    }
}
