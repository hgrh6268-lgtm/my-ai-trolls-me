package cn.mcai.platform;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;

import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * 服务端事件钩子。
 *
 * <p>Fabric 用 {@code ServerLifecycleEvents} 等回调实现，NeoForge 用
 * {@code @EventBusSubscriber} / 事件总线实现；业务代码只认这套接口。</p>
 */
public interface ServerHooks {

    void onServerStarted(Consumer<MinecraftServer> action);

    void onServerStopping(Consumer<MinecraftServer> action);

    void onServerTick(Consumer<MinecraftServer> action);

    /** 玩家在聊天栏发言；{@code message} 是去掉前后空白的纯文本。 */
    void onChat(BiConsumer<ServerPlayer, String> action);

    /** 伤害结算前拦截：返回 {@code false} 取消这次伤害。 */
    void allowDamage(Predicate<DamageEvent> predicate);

    void afterDamage(Consumer<DamageEvent> action);

    void afterDeath(BiConsumer<LivingEntity, DamageSource> action);

    /**
     * 方块破坏**之前**：返回 {@code false} 取消这次破坏（方块留下、不掉落、不耗耐久）。
     *
     * <p>刷新圣镐挖满 5 次后要靠它把镐“锁住”。Fabric 用
     * {@code PlayerBlockBreakEvents.BEFORE}，NeoForge 用可取消的 {@code BlockEvent.BreakEvent}。</p>
     */
    void beforeBlockBreak(Predicate<BlockBreakEvent> action);

    void afterBlockBreak(Consumer<BlockBreakEvent> action);

    void onPlayerJoin(Consumer<ServerPlayer> action);

    void onPlayerLeave(Consumer<ServerPlayer> action);

    /** 注册命令（{@code /mcai ...}）。 */
    void onRegisterCommands(Consumer<CommandDispatcher<CommandSourceStack>> action);

    /** 一次伤害的上下文。{@code blocked} 表示被盾牌等挡下。 */
    record DamageEvent(LivingEntity entity, DamageSource source,
                       float baseDamage, float damageTaken, boolean blocked) {
    }

    /** 一次方块破坏。{@code player} 可能是客户端玩家，调用方自己判断。 */
    record BlockBreakEvent(net.minecraft.server.level.ServerLevel level,
                           net.minecraft.world.entity.player.Player player,
                           net.minecraft.core.BlockPos pos,
                           net.minecraft.world.level.block.state.BlockState state) {
    }
}
