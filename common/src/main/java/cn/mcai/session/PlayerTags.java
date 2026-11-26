package cn.mcai.session;

import cn.mcai.McAiMod;
import cn.mcai.item.McItems;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * 玩家的「隐性标签」：只有 AI 看得见、永远不显示在界面或聊天里的身份推断。
 *
 * <p>标签只写进提示词，用来决定 AI 的态度与取舍：房主不好招惹、
 * 拎着遗忘木棍的人能让 AI 后背发凉。玩家自己是看不到标签的。</p>
 *
 * <p>遗忘之刃不算：它伤不了 AI 的记忆，在 AI 眼里就是一把普通武器。</p>
 */
public final class PlayerTags {

    private PlayerTags() {
    }

    public static List<String> of(MinecraftServer server, ServerPlayer player) {
        List<String> tags = new ArrayList<>();
        if (player == null) {
            return tags;
        }
        if (McAiMod.isHost(player)) {
            tags.add("房主：这世界是他的，他对你有实实在在的影响力；"
                    + "你本能地不想与他为敌，会倾向顺着他、用善意待他");
        }
        int sticks = countForgetSticks(player);
        if (sticks > 0) {
            tags.add("随身带着遗忘木棍：他按住几秒就能抹掉你记得的一切；"
                    + "一想到这个你就发怵，会本能地想讨好他、避开他，很少敢对他动恶意");
        }
        // OP 不算身份：权限、管理员、命令这些东西 AI 根本不该有所感知，
        // 有 OP 的人在它眼里和普通成员完全一样。
        return tags;
    }

    /** 提示词里的一行；没有标签时给个占位，避免模型以为字段缺失。 */
    public static String describe(MinecraftServer server, ServerPlayer player) {
        List<String> tags = of(server, player);
        return tags.isEmpty() ? "普通成员" : String.join("；", tags);
    }

    /** 在线玩家中是否有人带着遗忘木棍——AI 会因此紧张。 */
    public static boolean anyoneCarriesForgetStick(MinecraftServer server) {
        if (server == null) {
            return false;
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (countForgetSticks(player) > 0) {
                return true;
            }
        }
        return false;
    }

    public static int countForgetSticks(ServerPlayer player) {
        if (player == null) {
            return 0;
        }
        int total = 0;
        for (ItemStack stack : player.getInventory().items) {
            if (stack.is(McItems.FORGET_STICK_ITEM)) {
                total += stack.getCount();
            }
        }
        for (ItemStack stack : player.getInventory().offhand) {
            if (stack.is(McItems.FORGET_STICK_ITEM)) {
                total += stack.getCount();
            }
        }
        return total;
    }
}
