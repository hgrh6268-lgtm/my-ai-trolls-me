package cn.mcai.item;

import cn.mcai.McAiMod;
import cn.mcai.session.AiDirector;
import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetActionBarTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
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
 * 遗忘木棍的仪式，分两级：
 *
 * <p>右键一下只造成“极致痛苦”的威慑：闪屏、音效、粒子，并让界灵在聊天里疼一句；
 * 记忆和物品都不动。按住右键满 5 秒才会炸开紫白粒子、抹掉界灵记忆并消耗一根木棍。
 * 中途松手即取消，不消耗。</p>
 *
 * <p>计时与粒子都跑在服务端 tick 上，客户端不需要额外代码。</p>
 */
public final class ForgetRitual {
    /** 真正抹除记忆所需的按住时长（tick，20 TPS 下为 5 秒）。 */
    public static final int HOLD_TICKS = 100;
    private static final Map<UUID, Ritual> ACTIVE = new LinkedHashMap<>();

    private ForgetRitual() {
    }

    private record Ritual(UUID player, InteractionHand hand, long startTick) {
    }

    /** 右键按下：只威慑，不抹除；真正的抹除要靠 {@link #complete(ServerPlayer)}。 */
    public static boolean begin(net.minecraft.world.entity.player.Player player,
                                InteractionHand hand) {
        if (!(player instanceof ServerPlayer serverPlayer)) {
            return false;
        }
        AiDirector director = McAiMod.director();
        if (director == null) {
            serverPlayer.sendSystemMessage(Component.literal("AI 服务尚未启动。"));
            return false;
        }
        if (director.isEventActive()) {
            serverPlayer.sendSystemMessage(Component.literal("世界被冻结时，遗忘木棍用不了。"));
            return false;
        }
        MinecraftServer server = serverPlayer.getServer();
        if (server == null) {
            return false;
        }
        boolean fresh = !ACTIVE.containsKey(serverPlayer.getUUID());
        ACTIVE.put(serverPlayer.getUUID(),
                new Ritual(serverPlayer.getUUID(), hand, server.getTickCount()));
        if (fresh) {
            playPainEffects(serverPlayer);
            serverPlayer.sendSystemMessage(Component.literal(
                    "【遗忘木棍】剧痛袭来——记忆还在。想真的抹除，就别松手，按满 5 秒。"));
            director.feelPain(serverPlayer.getScoreboardName());
        }
        return true;
    }

    /**
     * 每个服务端 tick 调一次。自己数满 100 tick 就抹除——
     * 不依赖客户端是否同步了“正在使用物品”的标志（真人客户端与机器人行为不同）。
     * 真正中断只能靠 releaseUsing（松手）或玩家离线/换掉木棍。
     */
    public static void tick(MinecraftServer server) {
        if (ACTIVE.isEmpty()) {
            return;
        }
        long now = server.getTickCount();
        Iterator<Ritual> iterator = ACTIVE.values().iterator();
        while (iterator.hasNext()) {
            Ritual ritual = iterator.next();
            ServerPlayer player = server.getPlayerList().getPlayer(ritual.player());
            if (player == null || !stillHoldingStick(player, ritual.hand())) {
                iterator.remove();
                continue;
            }
            int age = (int) (now - ritual.startTick());
            if (age >= HOLD_TICKS) {
                iterator.remove();
                complete(player, ritual.hand());
                continue;
            }
            spawnSwirl(player, age);
            if (age % 10 == 0) {
                // 从 1 秒起显示，刚按下时不再出现“0/5 秒”
                int seconds = Math.min(5, age / 20 + (age % 20 == 0 ? 0 : 1));
                if (age < 20) {
                    seconds = 1;
                }
                player.connection.send(new ClientboundSetActionBarTextPacket(
                        Component.literal("记忆剥离中… " + seconds + "/5 秒  （松手取消）")
                                .withStyle(ChatFormatting.LIGHT_PURPLE)));
            }
        }
    }

    /** 只确认手里那根木棍还在；不看 isUsingItem 标志。 */
    private static boolean stillHoldingStick(ServerPlayer player, InteractionHand hand) {
        return !player.isRemoved() && player.getItemInHand(hand).is(McItems.FORGET_STICK_ITEM);
    }

    public static boolean isActive(ServerPlayer player) {
        return player != null && ACTIVE.containsKey(player.getUUID());
    }

    /** 按住满 5 秒：抹除记忆并消耗一根木棍。只有这里会动物品。 */
    public static void complete(ServerPlayer player) {
        Ritual ritual = ACTIVE.remove(player.getUUID());
        complete(player, ritual == null ? null : ritual.hand());
    }

    private static void complete(ServerPlayer player, InteractionHand hand) {
        Ritual ritual = ACTIVE.remove(player.getUUID());
        ServerLevel level = (ServerLevel) player.level();
        level.sendParticles(ParticleTypes.WITCH, player.getX(), player.getY() + 1.0,
                player.getZ(), 60, 0.8, 0.9, 0.8, 0.12);
        level.sendParticles(ParticleTypes.END_ROD, player.getX(), player.getY() + 1.0,
                player.getZ(), 40, 0.7, 0.9, 0.7, 0.08);
        level.sendParticles(ParticleTypes.DRAGON_BREATH, player.getX(), player.getY() + 1.0,
                player.getZ(), 24, 0.6, 0.6, 0.6, 0.05);
        level.playSound(null, player.blockPosition(), SoundEvents.ENDERMAN_SCREAM,
                SoundSource.PLAYERS, 0.7F, 1.25F);

        ItemStack stack = hand == null ? null : player.getItemInHand(hand);
        if (stack == null && ritual != null) {
            stack = player.getItemInHand(ritual.hand());
        }
        if (stack == null || !stack.is(McItems.FORGET_STICK_ITEM)) {
            stack = findStick(player);
        }
        if (!player.getAbilities().instabuild && stack != null) {
            stack.shrink(1);
        }
        player.connection.send(new ClientboundSetActionBarTextPacket(
                Component.literal("记忆已抹除。").withStyle(ChatFormatting.LIGHT_PURPLE)));

        AiDirector director = McAiMod.director();
        if (director != null) {
            director.forgetEverything(player.getScoreboardName());
        }
    }

    /** 中途松手：只取消，不消耗、不抹除。 */
    public static void cancel(ServerPlayer player) {
        if (ACTIVE.remove(player.getUUID()) == null) {
            return;
        }
        player.connection.send(new ClientboundSetActionBarTextPacket(
                Component.literal("仪式中断，记忆还在。").withStyle(ChatFormatting.GRAY)));
        player.sendSystemMessage(Component.literal("【遗忘木棍】仪式中断，记忆还在，木棍也没消耗。"));
    }

    /** 轻点一下的威慑：屏幕闪紫、刺耳声、粒子；不动记忆也不动物品。 */
    private static void playPainEffects(ServerPlayer player) {
        player.connection.send(new ClientboundSetTitlesAnimationPacket(2, 18, 6));
        player.connection.send(new ClientboundSetTitleTextPacket(
                Component.literal("极 致 痛 苦").withStyle(style -> style.withColor(0xFF4D6D))));
        player.connection.send(new ClientboundSetSubtitleTextPacket(
                Component.literal("只是威胁 · 按住右键 5 秒才会真的忘掉")
                        .withStyle(style -> style.withColor(0xE6DCFF))));
        ServerLevel level = (ServerLevel) player.level();
        level.playSound(null, player.blockPosition(), SoundEvents.ENDERMAN_SCREAM,
                SoundSource.PLAYERS, 0.5F, 1.6F);
        level.playSound(null, player.blockPosition(), SoundEvents.ENCHANTMENT_TABLE_USE,
                SoundSource.PLAYERS, 0.8F, 0.6F);
        level.sendParticles(ParticleTypes.WITCH, player.getX(), player.getY() + 1.0,
                player.getZ(), 20, 0.5, 0.6, 0.5, 0.06);
    }

    /** 按住期间一条向上的双螺旋：紫色 WITCH 与白色 END_ROD 交替。 */
    private static void spawnSwirl(ServerPlayer player, int age) {
        ServerLevel level = (ServerLevel) player.level();
        double progress = Math.min(1.0, age / (double) HOLD_TICKS);
        double radius = 1.15 - 0.55 * progress;
        double height = 2.2 * progress;
        int arms = 6;
        for (int i = 0; i < arms; i++) {
            double angle = age * 0.42 + i * (Math.PI * 2.0 / arms);
            double x = player.getX() + Math.cos(angle) * radius;
            double z = player.getZ() + Math.sin(angle) * radius;
            double y = player.getY() + 0.15 + height;
            boolean white = i % 2 == 0;
            level.sendParticles(white ? ParticleTypes.END_ROD : ParticleTypes.WITCH,
                    x, y, z, 1, 0.0, 0.02, 0.0, 0.0);
        }
        if (age % 8 == 0) {
            level.sendParticles(ParticleTypes.PORTAL, player.getX(), player.getY() + 1.0,
                    player.getZ(), 6, 0.5, 0.7, 0.5, 0.06);
        }
    }

    private static ItemStack findStick(ServerPlayer player) {
        for (ItemStack stack : player.getInventory().items) {
            if (stack.is(McItems.FORGET_STICK_ITEM)) {
                return stack;
            }
        }
        for (ItemStack stack : player.getInventory().offhand) {
            if (stack.is(McItems.FORGET_STICK_ITEM)) {
                return stack;
            }
        }
        return null;
    }

    /** 因为换手/断线留下的仪式在关服时清空。 */
    public static void reset() {
        ACTIVE.clear();
    }
}
