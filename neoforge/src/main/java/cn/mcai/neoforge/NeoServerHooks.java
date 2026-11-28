package cn.mcai.neoforge;

import cn.mcai.platform.ServerHooks;
import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.ServerChatEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** 用 NeoForge 事件总线实现 {@link ServerHooks}。 */
public final class NeoServerHooks implements ServerHooks {

    @Override
    public void onServerStarted(Consumer<MinecraftServer> action) {
        NeoForge.EVENT_BUS.addListener((ServerStartedEvent event) -> action.accept(event.getServer()));
    }

    @Override
    public void onServerStopping(Consumer<MinecraftServer> action) {
        NeoForge.EVENT_BUS.addListener((ServerStoppingEvent event) -> action.accept(event.getServer()));
    }

    @Override
    public void onServerTick(Consumer<MinecraftServer> action) {
        NeoForge.EVENT_BUS.addListener((ServerTickEvent.Post event) ->
                action.accept(event.getServer()));
    }

    @Override
    public void onChat(BiConsumer<ServerPlayer, String> action) {
        NeoForge.EVENT_BUS.addListener((ServerChatEvent event) ->
                action.accept(event.getPlayer(), event.getRawText()));
    }

    @Override
    public void allowDamage(Predicate<DamageEvent> predicate) {
        NeoForge.EVENT_BUS.addListener((LivingIncomingDamageEvent event) -> {
            boolean allowed = predicate.test(new DamageEvent(event.getEntity(), event.getSource(),
                    event.getAmount(), event.getAmount(), false));
            if (!allowed) {
                event.setCanceled(true);
            }
        });
    }

    @Override
    public void afterDamage(Consumer<DamageEvent> action) {
        NeoForge.EVENT_BUS.addListener((LivingDamageEvent.Post event) ->
                action.accept(new DamageEvent(event.getEntity(), event.getSource(),
                        event.getNewDamage(), event.getNewDamage(), false)));
    }

    @Override
    public void afterDeath(BiConsumer<LivingEntity, DamageSource> action) {
        NeoForge.EVENT_BUS.addListener((LivingDeathEvent event) ->
                action.accept(event.getEntity(), event.getSource()));
    }

    @Override
    public void beforeBlockBreak(java.util.function.Predicate<BlockBreakEvent> action) {
        NeoForge.EVENT_BUS.addListener((BlockEvent.BreakEvent event) -> {
            if (event.getLevel() instanceof net.minecraft.server.level.ServerLevel level
                    && event.getPlayer() instanceof Player player
                    && !action.test(new BlockBreakEvent(level, player,
                    event.getPos(), event.getState()))) {
                event.setCanceled(true);
            }
        });
    }

    @Override
    public void afterBlockBreak(Consumer<BlockBreakEvent> action) {
        NeoForge.EVENT_BUS.addListener((BlockEvent.BreakEvent event) -> {
            if (event.getLevel() instanceof net.minecraft.server.level.ServerLevel level
                    && event.getPlayer() instanceof Player player) {
                action.accept(new BlockBreakEvent(level, player, event.getPos(), event.getState()));
            }
        });
    }

    @Override
    public void onPlayerJoin(Consumer<ServerPlayer> action) {
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedInEvent event) -> {
            if (event.getEntity() instanceof ServerPlayer player) {
                action.accept(player);
            }
        });
    }

    @Override
    public void onPlayerLeave(Consumer<ServerPlayer> action) {
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedOutEvent event) -> {
            if (event.getEntity() instanceof ServerPlayer player) {
                action.accept(player);
            }
        });
    }

    @Override
    public void onRegisterCommands(Consumer<CommandDispatcher<CommandSourceStack>> action) {
        NeoForge.EVENT_BUS.addListener((RegisterCommandsEvent event) ->
                action.accept(event.getDispatcher()));
    }
}
