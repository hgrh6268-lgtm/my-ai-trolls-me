package cn.mcai.item;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetActionBarTextPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 隐身木棍的长按 5 秒切换（服务端 tick 计时，断点续接）。
 *
 * <p>ACTIVE 只放"正在按住"的人；CARRIED 放松手时保留的进度。
 * 再次按下时把 CARRIED 接上，满 5 秒翻转 {@link StealthState} 的开关。</p>
 */
public final class StealthToggleRitual {

    private static final int REPORT_EVERY = 20;
    private static final Map<UUID, Active> ACTIVE = new LinkedHashMap<>();
    private static final Map<UUID, Integer> CARRIED = new LinkedHashMap<>();

    private record Active(UUID player, InteractionHand hand, long startTick, int carried) {
    }

    private StealthToggleRitual() {
    }

    /** 右键按下：开始或接着上次中断的进度。 */
    public static void begin(ServerPlayer player, InteractionHand hand) {
        if (player == null || ACTIVE.containsKey(player.getUUID())) {
            return;
        }
        MinecraftServer server = player.getServer();
        long now = server == null ? 0L : server.getTickCount();
        int carried = CARRIED.getOrDefault(player.getUUID(), 0);
        ACTIVE.put(player.getUUID(), new Active(player.getUUID(), hand, now, carried));
        if (carried > 0) {
            player.connection.send(new ClientboundSetActionBarTextPacket(Component.literal(
                    "接着上次继续 · 已保留 " + carried / 20 + " 秒")
                    .withStyle(ChatFormatting.GRAY)));
        }
    }

    public static void tick(MinecraftServer server) {
        if (ACTIVE.isEmpty()) {
            return;
        }
        long now = server.getTickCount();
        Iterator<Active> iterator = ACTIVE.values().iterator();
        while (iterator.hasNext()) {
            Active ritual = iterator.next();
            ServerPlayer player = server.getPlayerList().getPlayer(ritual.player());
            if (player == null || !McItems.isStealthStick(player.getItemInHand(ritual.hand()))) {
                iterator.remove();
                continue;
            }
            int age = ritual.carried() + (int) (now - ritual.startTick());
            if (age >= StealthState.TOGGLE_TICKS) {
                iterator.remove();
                CARRIED.remove(ritual.player());
                complete(player);
                continue;
            }
            if (age > 0 && age % REPORT_EVERY == 0) {
                player.connection.send(new ClientboundSetActionBarTextPacket(
                        Component.literal("隐身切换中… " + (age / 20) + "/5 秒")
                                .withStyle(ChatFormatting.AQUA)));
            }
        }
    }

    /** 松手：暂停，进度存进 CARRIED，ACTIVE 里移除（不再 tick）。 */
    public static void cancel(ServerPlayer player) {
        if (player == null) {
            return;
        }
        Active ritual = ACTIVE.remove(player.getUUID());
        if (ritual == null) {
            return;
        }
        MinecraftServer server = player.getServer();
        long now = server == null ? ritual.startTick() : server.getTickCount();
        int held = Math.max(0, (int) (now - ritual.startTick()));
        int carried = Math.min(StealthState.TOGGLE_TICKS, ritual.carried() + held);
        // 满 5 秒后 complete 已移除 ACTIVE，此时若还有一次 use 把人重新加进来、
        // 紧接着松手，carried 会是 0；不足 1 秒不存也不提示，免得弹"已保留 0 秒"。
        if (carried >= 20 && carried < StealthState.TOGGLE_TICKS) {
            CARRIED.put(player.getUUID(), carried);
            player.connection.send(new ClientboundSetActionBarTextPacket(
                    Component.literal("切换中断 · 已保留 " + carried / 20 + " 秒，接着按可继续")
                            .withStyle(ChatFormatting.GRAY)));
        } else {
            CARRIED.remove(player.getUUID());
        }
    }

    private static void complete(ServerPlayer player) {
        boolean hidden = StealthState.toggle(player.getUUID(), player.getScoreboardName());
        cn.mcai.McAiMod.directorForStealth().ifPresent(d -> d.noteStealthDisappeared(player, hidden));
        player.connection.send(new ClientboundSetActionBarTextPacket(
                Component.literal(hidden
                                ? "隐身已开启 · AI 将无法记录与选中你"
                                : "隐身已关闭 · AI 重新看得见你")
                        .withStyle(hidden ? ChatFormatting.DARK_PURPLE : ChatFormatting.GREEN)));
    }

    public static void clear(ServerPlayer player) {
        if (player != null) {
            ACTIVE.remove(player.getUUID());
            CARRIED.remove(player.getUUID());
        }
    }

    public static void reset() {
        ACTIVE.clear();
        CARRIED.clear();
    }
}
