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
            new AiStatusPayload(AiPhase.IDLE, "待命", "正常", -1, 0, true, "界灵");
    /** 上面这份状态是什么时候生成的：补发给新玩家时要把倒计时按流逝时间扣掉。 */
    private static volatile long lastAt = System.nanoTime();

    private AiStatus() {
    }

    public static AiStatusPayload current() {
        return last;
    }

    public static void broadcast(MinecraftServer server, AiPhase phase, String detail,
                                 String stateName, int secondsToEvent, int freezeRemaining,
                                 boolean freezeTimer) {
        AiStatusPayload payload = new AiStatusPayload(
                phase == null ? AiPhase.IDLE : phase,
                trim(detail, AiStatusPayload.MAX_DETAIL),
                trim(stateName, AiStatusPayload.MAX_STATE),
                secondsToEvent,
                freezeRemaining,
                freezeTimer,
                trim(cn.mcai.McAiMod.displayName(), AiStatusPayload.MAX_NAME)
        );
        last = payload;
        lastAt = System.nanoTime();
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

    /**
     * 只发给单个玩家，用于打开面板时同步一次。
     *
     * <p>补发的是上次广播的快照，倒计时得按“过了多久”扣一下——否则玩家在求情中途
     * 开一次面板，屏幕上的倒计时会从满秒重新跳。</p>
     */
    public static void sendTo(ServerPlayer player) {
        if (player == null || !McAiPlatform.get().canSend(player, AiStatusPayload.TYPE)) {
            return;
        }
        AiStatusPayload payload = last;
        int remaining = payload.freezeRemaining();
        if (remaining > 0) {
            long elapsed = (System.nanoTime() - lastAt) / 1_000_000_000L;
            remaining = (int) Math.max(1, remaining - elapsed);
        }
        if (remaining != payload.freezeRemaining()) {
            payload = new AiStatusPayload(payload.phase(), payload.detail(), payload.stateName(),
                    payload.secondsToEvent(), remaining, payload.freezeTimer(), payload.name());
        }
        McAiPlatform.get().sendToPlayer(player, payload);
    }

    public static void reset(MinecraftServer server) {
        broadcast(server, AiPhase.IDLE, "待命", "正常", -1, 0, true);
    }

    private static String trim(String value, int max) {
        if (value == null) {
            return "";
        }
        String clean = value.replace('\n', ' ').replace('\r', ' ').strip();
        return clean.length() <= max ? clean : clean.substring(0, max);
    }
}
