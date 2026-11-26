package cn.mcai.session;

import cn.mcai.platform.McAiPlatform;
import cn.mcai.network.AiPhase;
import cn.mcai.network.AiStatusPayload;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;

/**
 * AI 状态的唯一出口：阶段变化时广播给所有安装了本模组的客户端，
 * 玩家打开面板时也会补发一份最新状态。
 */
public final class AiStatus {
    private static volatile AiStatusPayload last =
            new AiStatusPayload(AiPhase.IDLE, "待命", "正常", -1, "界灵");

    private AiStatus() {
    }

    public static AiStatusPayload current() {
        return last;
    }

    public static void broadcast(MinecraftServer server, AiPhase phase, String detail,
                                 String stateName, int secondsToEvent) {
        AiStatusPayload payload = new AiStatusPayload(
                phase == null ? AiPhase.IDLE : phase,
                trim(detail, AiStatusPayload.MAX_DETAIL),
                trim(stateName, AiStatusPayload.MAX_STATE),
                secondsToEvent,
                trim(cn.mcai.McAiMod.displayName(), AiStatusPayload.MAX_NAME)
        );
        last = payload;
        if (server == null) {
            return;
        }
        List<ServerPlayer> players = server.getPlayerList().getPlayers();
        for (ServerPlayer player : players) {
            if (McAiPlatform.get().canSend(player, AiStatusPayload.TYPE)) {
                McAiPlatform.get().sendToPlayer(player, payload);
            }
        }
    }

    /** 只发给单个玩家，用于打开面板时同步一次。 */
    public static void sendTo(ServerPlayer player) {
        if (player != null && McAiPlatform.get().canSend(player, AiStatusPayload.TYPE)) {
            McAiPlatform.get().sendToPlayer(player, last);
        }
    }

    public static void reset(MinecraftServer server) {
        broadcast(server, AiPhase.IDLE, "待命", "正常", -1);
    }

    private static String trim(String value, int max) {
        if (value == null) {
            return "";
        }
        String clean = value.replace('\n', ' ').replace('\r', ' ').strip();
        return clean.length() <= max ? clean : clean.substring(0, max);
    }
}
