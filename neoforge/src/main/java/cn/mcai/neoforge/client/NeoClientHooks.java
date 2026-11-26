package cn.mcai.neoforge.client;

import cn.mcai.platform.ClientHooks;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.function.Consumer;

/** 用 NeoForge 事件实现客户端钩子。 */
public final class NeoClientHooks implements ClientHooks {
    private final IEventBus modBus;

    public NeoClientHooks(IEventBus modBus) {
        this.modBus = modBus;
    }

    @Override
    public void registerKeyMapping(KeyMapping mapping) {
        modBus.addListener((RegisterKeyMappingsEvent event) -> event.register(mapping));
    }

    @Override
    public void onClientTick(Consumer<Minecraft> action) {
        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post event) ->
                action.accept(Minecraft.getInstance()));
    }

    @Override
    public void onHudRender(Consumer<GuiGraphics> action) {
        modBus.addListener((RegisterGuiLayersEvent event) ->
                event.registerAboveAll(
                        ResourceLocation.fromNamespaceAndPath("mcai", "status"),
                        (graphics, deltaTracker) -> action.accept(graphics)));
    }

    @Override
    public void onDisconnect(Runnable action) {
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) ->
                action.run());
    }

    @Override
    public void sendToServer(CustomPacketPayload payload) {
        PacketDistributor.sendToServer(payload);
    }

    @Override
    public boolean canSendToServer(CustomPacketPayload.Type<?> type) {
        return true;
    }
}
