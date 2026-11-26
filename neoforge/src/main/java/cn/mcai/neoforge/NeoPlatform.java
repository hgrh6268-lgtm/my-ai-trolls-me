package cn.mcai.neoforge;

import cn.mcai.platform.Platform;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.nio.file.Path;

/** NeoForge 侧的 {@link Platform} 实现。 */
public final class NeoPlatform implements Platform {
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems("mcai");
    private static final DeferredRegister<CreativeModeTab> TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, "mcai");

    /** 把延迟注册器挂到 mod 事件总线上（必须在 mod 构造函数里、注册事件之前）。 */
    public void attach(IEventBus modBus) {
        ITEMS.register(modBus);
        TABS.register(modBus);
    }

    @Override
    public Path configDir() {
        return FMLPaths.CONFIGDIR.get();
    }

    @Override
    public String loaderName() {
        return "neoforge";
    }

    @Override
    public void sendToPlayer(ServerPlayer player, CustomPacketPayload payload) {
        if (player != null) {
            PacketDistributor.sendToPlayer(player, payload);
        }
    }

    @Override
    public boolean canSend(ServerPlayer player, CustomPacketPayload.Type<?> type) {
        // NeoForge 会给没装模组的客户端直接丢掉未知包，不会报错
        return player != null;
    }

    @Override
    public void registerItem(String name, java.util.function.Supplier<Item> item) {
        ITEMS.register(name, item);
    }

    @Override
    public void registerCreativeTab(String name, CreativeModeTab tab) {
        TABS.register(name, () -> tab);
    }

    static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("mcai", path);
    }

    private static Registry<?> unused() {
        return null;
    }
}
