package cn.mcai.session;

import cn.mcai.platform.McAiPlatform;
import cn.mcai.action.ActionDefinition;
import cn.mcai.network.RevealCard;
import cn.mcai.network.RevealPayload;
import cn.mcai.network.RevealPhase;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;

/** 把五个候选和裁决结果发给客户端，用来播放全屏抽卡动画。 */
public final class RevealBroadcaster {

    private static RevealPayload last;

    private RevealBroadcaster() {
    }

    public static void roll(MinecraftServer server, List<ActionDefinition> actions) {
        RevealPayload payload = build(RevealPhase.ROLL, actions, "", "");
        last = payload;
        broadcast(server, payload);
    }

    public static void result(MinecraftServer server, List<ActionDefinition> actions,
                              String chosenId, String reason) {
        RevealPayload payload = build(RevealPhase.RESULT, actions,
                chosenId == null ? "" : chosenId, reason == null ? "" : reason);
        last = payload;
        broadcast(server, payload);
    }

    public static void sendLast(ServerPlayer player) {
        if (player != null && last != null
                && McAiPlatform.get().canSend(player, RevealPayload.TYPE)) {
            McAiPlatform.get().sendToPlayer(player, last);
        }
    }

    public static RevealPayload build(RevealPhase phase, List<ActionDefinition> actions,
                                      String chosenId, String reason) {
        List<RevealCard> cards = new ArrayList<>();
        if (actions != null) {
            for (ActionDefinition action : actions) {
                cards.add(new RevealCard(
                        action.id(),
                        action.title(),
                        action.description(),
                        action.alignment().name().toLowerCase(java.util.Locale.ROOT),
                        action.targetMode().name()
                ));
            }
        }
        return new RevealPayload(phase, List.copyOf(cards), chosenId, reason);
    }

    private static void broadcast(MinecraftServer server, RevealPayload payload) {
        if (server == null) {
            return;
        }
        int sent = 0;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (McAiPlatform.get().canSend(player, RevealPayload.TYPE)) {
                McAiPlatform.get().sendToPlayer(player, payload);
                sent++;
            }
        }
        org.slf4j.LoggerFactory.getLogger("mcai/reveal")
                .info("抽卡画面已发送给 {} 名玩家（阶段 {}）", sent, payload.phase());
    }
}
