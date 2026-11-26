package cn.mcai.session;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Stops world and player simulation while leaving the network layer alive so
 * vanilla chat keeps working. All state changes happen on the server thread.
 */
public final class FreezeController {
    private static final Logger LOGGER = LoggerFactory.getLogger("mcai/freeze");

    private static boolean frozen;
    private static MinecraftServer activeServer;
    private static final Map<UUID, FrozenPlayer> PLAYERS = new LinkedHashMap<>();

    private FreezeController() {
    }

    public static boolean isFrozen() {
        return frozen;
    }

    public static void freeze(MinecraftServer server) {
        if (server == null || frozen) {
            return;
        }
        activeServer = server;
        frozen = true;
        PLAYERS.clear();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            PLAYERS.put(player.getUUID(), FrozenPlayer.of(player));
            player.setDeltaMovement(Vec3.ZERO);
            player.hurtMarked = true;
        }
        try {
            server.tickRateManager().setFrozen(true);
            server.tickRateManager().setTickRate(20.0F);
        } catch (RuntimeException exception) {
            LOGGER.error("Could not freeze the server tick manager", exception);
        }
    }

    public static void unfreeze(MinecraftServer server) {
        if (!frozen && PLAYERS.isEmpty()) {
            return;
        }
        MinecraftServer target = server != null ? server : activeServer;
        frozen = false;
        if (target != null) {
            try {
                target.tickRateManager().setFrozen(false);
                target.tickRateManager().setTickRate(20.0F);
            } catch (RuntimeException exception) {
                LOGGER.error("Could not unfreeze the server tick manager", exception);
            }
        }
        for (FrozenPlayer snapshot : PLAYERS.values()) {
            if (target == null) {
                break;
            }
            ServerPlayer player = target.getPlayerList().getPlayer(snapshot.playerId);
            if (player == null) {
                continue;
            }
            // 骑着东西的人不要传送：传送会强制下马，而裁决刚召来的坐骑
            // （温顺的凋零、幻影骏马等）会在下一 tick 因“骑手不在车上”被清掉。
            if (player.getVehicle() != null) {
                continue;
            }
            try {
                player.teleportTo(snapshot.level, snapshot.x, snapshot.y, snapshot.z,
                        snapshot.yaw, snapshot.pitch);
                player.setDeltaMovement(Vec3.ZERO);
                player.fallDistance = 0.0F;
                player.hurtMarked = true;
            } catch (RuntimeException exception) {
                LOGGER.warn("Could not restore frozen player position for {}", player.getUUID(), exception);
            }
        }
        PLAYERS.clear();
        activeServer = null;
    }

    private record FrozenPlayer(UUID playerId, net.minecraft.server.level.ServerLevel level,
                                double x, double y, double z, float yaw, float pitch) {
        static FrozenPlayer of(ServerPlayer player) {
            return new FrozenPlayer(player.getUUID(), player.serverLevel(),
                    player.getX(), player.getY(), player.getZ(),
                    player.getYRot(), player.getXRot());
        }
    }
}
