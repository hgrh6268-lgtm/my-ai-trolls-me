package cn.mcai.platform;

import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;

import java.nio.file.Path;
import java.util.function.Supplier;

/**
 * 加载器差异的唯一出口（服务端侧）。
 *
 * <p>业务代码只调这里，不直接 import 任何 {@code net.fabricmc} / {@code net.neoforged}。
 * 每个加载器模块提供一个实现，在入口里 {@link McAiPlatform#install} 装进来。</p>
 */
public interface Platform {

    /** 配置目录，例如 {@code config/mcai.json} 所在的位置。 */
    Path configDir();

    /** {@code "fabric"} 或 {@code "neoforge"}，用于日志与状态显示。 */
    String loaderName();

    /** 给某个玩家发一个自定义包（S2C）。 */
    void sendToPlayer(ServerPlayer player, CustomPacketPayload payload);

    /** 对方客户端装了这个模组、能收这个包吗。 */
    boolean canSend(ServerPlayer player, CustomPacketPayload.Type<?> type);

    /**
     * 注册物品（由加载器在合适的时机落进注册表）。
     *
     * <p>传的是 {@code Supplier} 而不是实例：NeoForge 在 mod 构造阶段注册表已经冻结，
     * {@code new Item(...)} 会直接抛 "Registry is already frozen"，
     * 必须等注册事件里再构造。Fabric 侧则立即取用。</p>
     */
    void registerItem(String name, Supplier<Item> item);

    /** 注册创造模式物品栏页签。 */
    void registerCreativeTab(String name, CreativeModeTab tab);
}
