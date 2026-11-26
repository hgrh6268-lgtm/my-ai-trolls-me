package cn.mcai.platform;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import java.util.function.Consumer;

/**
 * 客户端侧的加载器差异：按键注册、每帧回调、HUD 绘制、断线清理、往服务端发包。
 */
public interface ClientHooks {

    void registerKeyMapping(KeyMapping mapping);

    void onClientTick(Consumer<Minecraft> action);

    void onHudRender(Consumer<GuiGraphics> action);

    void onDisconnect(Runnable action);

    void sendToServer(CustomPacketPayload payload);

    boolean canSendToServer(CustomPacketPayload.Type<?> type);
}
