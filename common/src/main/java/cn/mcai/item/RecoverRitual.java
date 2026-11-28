package cn.mcai.item;

import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetActionBarTextPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 刷新系列物品的“长按右键 20 秒恢复”。
 *
 * <p>两件物品共用一套计时：</p>
 * <ul>
 *   <li>刷新木棍：用掉一次后进入耗尽，长按恢复成可用（次数无限，只是每次都要重新充能）；</li>
 *   <li>刷新圣镐：挖满 5 次后锁定，长按恢复成满 5 次。</li>
 * </ul>
 *
 * <p>计时跑在服务端 tick 上（和遗忘木棍一样），不依赖客户端同步的
 * {@code isUsingItem} 标志——真人客户端和机器人的行为不一样。</p>
 *
 * <p><b>断点蓄力</b>：中途松手不再从头开始，已蓄的 tick 写进物品 NBT
 * （{@link RefreshState#charge(ItemStack)}），下次按住从原来的位置接着走；
 * 换手/掉线也保留，只有真正满 20 秒才清零。恢复完成后还会给 2 秒冷却，
 * 免得刚松手就被下一次右键当成“触发刷新”。</p>
 */
public final class RecoverRitual {

    private static final int REPORT_EVERY = 10;
    private static final Map<UUID, Active> ACTIVE = new LinkedHashMap<>();

    private RecoverRitual() {
    }

    /** 恢复的是哪件物品。 */
    public enum Kind {
        STICK,
        PICKAXE
    }

    /** carried：按下之前已经蓄好的 tick，断点续接就从这里起算。 */
    private record Active(UUID player, InteractionHand hand, Kind kind,
                          long startTick, int carried) {
    }

    /** 右键按下：开始（或继续）一次长按。已经恢复中就不重复发消息。 */
    public static void begin(ServerPlayer player, InteractionHand hand, Kind kind) {
        if (player == null) {
            return;
        }
        MinecraftServer server = player.getServer();
        if (server == null) {
            return;
        }
        // 已经在蓄力：不要覆盖，否则 carried 被清零，断点就丢了
        if (ACTIVE.containsKey(player.getUUID())) {
            return;
        }
        int carried = RefreshState.charge(player.getItemInHand(hand));
        ACTIVE.put(player.getUUID(),
                new Active(player.getUUID(), hand, kind, server.getTickCount(), carried));
        ServerLevel level = (ServerLevel) player.level();
        level.playSound(null, player.blockPosition(), SoundEvents.ENCHANTMENT_TABLE_USE,
                SoundSource.PLAYERS, 0.5F, 1.35F);
        int done = carried / 20;
        String resume = carried > 0 ? "（接着上次的 " + done + " 秒继续）" : "";
        player.sendSystemMessage(Component.literal(kind == Kind.STICK
                ? "【刷新木棍】正在重新编织……按住右键别松，满 20 秒会重新充能。" + resume
                : "【刷新圣镐】镐刃在重新凝结……按住右键别松，满 20 秒恢复 5 次挖掘。" + resume));
    }

    /** 每个服务端 tick 调一次。 */
    public static void tick(MinecraftServer server) {
        if (ACTIVE.isEmpty()) {
            return;
        }
        long now = server.getTickCount();
        Iterator<Active> iterator = ACTIVE.values().iterator();
        while (iterator.hasNext()) {
            Active ritual = iterator.next();
            ServerPlayer player = server.getPlayerList().getPlayer(ritual.player());
            if (player == null || !holding(player, ritual)) {
                // 换手/掉线也保留已经蓄好的部分
                if (player != null) {
                    pause(player, ritual, (int) (now - ritual.startTick()));
                }
                iterator.remove();
                continue;
            }
            int age = ritual.carried() + (int) (now - ritual.startTick());
            if (age >= RefreshState.HOLD_TICKS) {
                iterator.remove();
                complete(player, ritual);
                continue;
            }
            // 每 10 tick 把进度落到物品上：客户端进度条和断点续接都读它
            if (age % REPORT_EVERY == 0) {
                RefreshState.setCharge(player.getItemInHand(ritual.hand()), age);
                player.inventoryMenu.broadcastChanges();
            }
            spawnSwirl(player, age);
            if (age % REPORT_EVERY == 0) {
                int total = RefreshState.HOLD_TICKS / 20;
                int seconds = Math.min(total, age / 20);
                if (seconds < 1) {
                    seconds = 1;
                }
                player.connection.send(new ClientboundSetActionBarTextPacket(
                        Component.literal("重新充能中… " + seconds + "/" + total
                                        + " 秒  （松手会保留进度）")
                                .withStyle(ChatFormatting.AQUA)));
            }
        }
    }

    /** 松手：暂停，已蓄的进度留在物品上，下次接着按。 */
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
        pause(player, ritual, (int) (now - ritual.startTick()));
    }

    /** 把这一段按住的 tick 存进物品，并给出“已保留几秒”的提示。 */
    private static void pause(ServerPlayer player, Active ritual, int heldTicks) {
        int total = Math.max(0, ritual.carried() + Math.max(0, heldTicks));
        RefreshState.setCharge(player.getItemInHand(ritual.hand()), total);
        player.inventoryMenu.broadcastChanges();
        if (total > 0 && total < RefreshState.HOLD_TICKS) {
            player.connection.send(new ClientboundSetActionBarTextPacket(
                    Component.literal("充能中断 · 已保留 " + total / 20 + " 秒，接着按可继续")
                            .withStyle(ChatFormatting.GRAY)));
        }
    }

    /** 满 20 秒：把物品恢复成可用。 */
    public static void complete(ServerPlayer player) {
        Active ritual = ACTIVE.remove(player.getUUID());
        if (ritual != null) {
            complete(player, ritual);
        }
    }

    private static void complete(ServerPlayer player, Active ritual) {
        ItemStack stack = player.getItemInHand(ritual.hand());
        if (!McItems.isRefresh(stack, ritual.kind())) {
            // 期间换了手/换了物品：这次不算，物品状态不动
            return;
        }
        if (ritual.kind() == Kind.STICK) {
            RefreshState.setSpent(stack, false);
        } else {
            RefreshState.setUsedCount(stack, 0);
        }
        // 满 20 秒才清零进度，并上 2 秒冷却：刚恢复完不会立刻又触发刷新
        RefreshState.setCharge(stack, 0);
        RefreshState.beginCooldown(stack, player.level());
        player.inventoryMenu.broadcastChanges();

        ServerLevel level = (ServerLevel) player.level();
        level.sendParticles(ParticleTypes.END_ROD, player.getX(), player.getY() + 1.0,
                player.getZ(), 40, 0.6, 0.9, 0.6, 0.1);
        level.sendParticles(ParticleTypes.ELECTRIC_SPARK, player.getX(), player.getY() + 1.0,
                player.getZ(), 24, 0.5, 0.7, 0.5, 0.08);
        level.playSound(null, player.blockPosition(), SoundEvents.PLAYER_LEVELUP,
                SoundSource.PLAYERS, 0.6F, 1.6F);
        player.connection.send(new ClientboundSetActionBarTextPacket(
                Component.literal((ritual.kind() == Kind.STICK ? "刷新木棍已重新充能"
                                : "刷新圣镐已恢复（5 次）") + " · 2 秒冷却中")
                        .withStyle(ChatFormatting.AQUA)));
    }

    public static boolean isActive(ServerPlayer player) {
        return player != null && ACTIVE.containsKey(player.getUUID());
    }

    private static boolean holding(ServerPlayer player, Active ritual) {
        return !player.isRemoved() && McItems.isRefresh(player.getItemInHand(ritual.hand()),
                ritual.kind());
    }

    /** 一圈向上升的青色火花。 */
    private static void spawnSwirl(ServerPlayer player, int age) {
        ServerLevel level = (ServerLevel) player.level();
        double progress = Math.min(1.0, age / (double) RefreshState.HOLD_TICKS);
        double radius = 0.95 - 0.35 * progress;
        double height = 1.9 * progress;
        for (int i = 0; i < 6; i++) {
            double angle = age * 0.35 + i * (Math.PI * 2.0 / 6.0);
            double x = player.getX() + Math.cos(angle) * radius;
            double z = player.getZ() + Math.sin(angle) * radius;
            double y = player.getY() + 0.2 + height;
            level.sendParticles(i % 2 == 0 ? ParticleTypes.END_ROD : ParticleTypes.ELECTRIC_SPARK,
                    x, y, z, 1, 0.0, 0.02, 0.0, 0.0);
        }
    }

    /** 关服/换人时清空。 */
    public static void reset() {
        ACTIVE.clear();
    }
}
