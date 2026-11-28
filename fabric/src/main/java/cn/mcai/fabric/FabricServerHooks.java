package cn.mcai.fabric;

import cn.mcai.platform.ServerHooks;
import com.mojang.brigadier.CommandDispatcher;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;

import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** 用 Fabric API 的回调实现 {@link ServerHooks}。 */
public final class FabricServerHooks implements ServerHooks {

    @Override
    public void onServerStarted(Consumer<MinecraftServer> action) {
        ServerLifecycleEvents.SERVER_STARTED.register(action::accept);
    }

    @Override
    public void onServerStopping(Consumer<MinecraftServer> action) {
        ServerLifecycleEvents.SERVER_STOPPING.register(action::accept);
    }

    @Override
    public void onServerTick(Consumer<MinecraftServer> action) {
        ServerTickEvents.END_SERVER_TICK.register(action::accept);
    }

    @Override
    public void onChat(BiConsumer<ServerPlayer, String> action) {
        ServerMessageEvents.CHAT_MESSAGE.register((message, sender, params) ->
                action.accept(sender, message.signedContent()));
    }

    @Override
    public void allowDamage(Predicate<DamageEvent> predicate) {
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) ->
                predicate.test(new DamageEvent(entity, source, amount, amount, false)));
    }

    @Override
    public void afterDamage(Consumer<DamageEvent> action) {
        ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, baseDamage, damageTaken,
                                                       blocked) ->
                action.accept(new DamageEvent(entity, source, baseDamage, damageTaken, blocked)));
    }

    @Override
    public void afterDeath(BiConsumer<LivingEntity, DamageSource> action) {
        ServerLivingEntityEvents.AFTER_DEATH.register(action::accept);
    }

    @Override
    public void beforeBlockBreak(java.util.function.Predicate<BlockBreakEvent> action) {
        PlayerBlockBreakEvents.BEFORE.register((world, player, pos, state, blockEntity) ->
                action.test(new BlockBreakEvent(
                        world instanceof ServerLevel level ? level : null,
                        player, pos, state)));
    }

    @Override
    public void afterBlockBreak(Consumer<BlockBreakEvent> action) {
        PlayerBlockBreakEvents.AFTER.register((world, player, pos, state, blockEntity) ->
                action.accept(new BlockBreakEvent(
                        world instanceof ServerLevel level ? level : null,
                        player, pos, state)));
    }

    @Override
    public void onPlayerJoin(Consumer<ServerPlayer> action) {
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            if (handler.player != null) {
                action.accept(handler.player);
            }
        });
    }

    @Override
    public void onPlayerLeave(Consumer<ServerPlayer> action) {
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            if (handler.player != null) {
                action.accept(handler.player);
            }
        });
    }

    @Override
    public void onRegisterCommands(Consumer<CommandDispatcher<CommandSourceStack>> action) {
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
                action.accept(dispatcher));
    }
}
