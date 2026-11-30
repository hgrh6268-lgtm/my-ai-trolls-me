package cn.mcai.item;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.resources.ResourceLocation;

import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * 隐身战甲的服务端效果：常驻抗性 II、隐身药效、静止叠加速度。
 *
 * <p>每 10 秒判一次：静止 +1 级（上限速度 X = amplifier 9），移动 -1 级
 * （保底速度 II = amplifier 1）。速度用属性修饰符实现，避免和 AI 的
 * EFFECT 指令抢同一个药效槽。</p>
 */
public final class StealthArmorEffects {

    private static final ResourceLocation SPEED_ID =
            ResourceLocation.fromNamespaceAndPath("mcai", "stealth_armor_speed");
    private static final int CHECK_TICKS = 200; // 10 秒
    private static final int MAX_LEVEL = 9;     // 速度 X
    private static final int MIN_LEVEL = 1;     // 速度 II
    /** 每级速度对应的属性修饰符增量：level 1 -> 0.2（速度 II）。 */
    private static final double SPEED_PER_LEVEL = 0.2D;
    /** 上次检查时的位置，用来判断这 10 秒有没有动过。 */
    private static final Map<ServerPlayer, net.minecraft.world.phys.Vec3> LAST_POS =
            new WeakHashMap<>();
    /** 隐身药效是我们加的（用来在渐显开始时精确撤掉，不误伤玩家自己的药水）。 */
    private static final java.util.Set<UUID> INVISIBILITY_ADDED =
            java.util.concurrent.ConcurrentHashMap.newKeySet();

    private StealthArmorEffects() {
    }

    /** 每 10 秒对每个在线玩家检查一次。 */
    public static void tick10(ServerPlayer player) {
        boolean wearing = false;
        for (net.minecraft.world.item.ItemStack piece : player.getArmorSlots()) {
            if (McItems.isStealthArmor(piece)) {
                wearing = true;
                break;
            }
        }
        if (!wearing) {
            clear(player);
            return;
        }

        // 常驻抗性 II + 隐身（只有"完全透明"的前 5 分钟才需要原版隐身药效；
        // 渐显阶段必须撤掉，否则玩家本体仍然是看不见的，渐变就白做了）
        player.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 400, 1, false, false));
        if (StealthState.isFullyHiddenByArmor(player, System.currentTimeMillis())) {
            player.addEffect(new MobEffectInstance(MobEffects.INVISIBILITY, 400, 0, false, false));
            INVISIBILITY_ADDED.add(player.getUUID());
        } else if (INVISIBILITY_ADDED.remove(player.getUUID())) {
            // 只撤自己加的那一条，玩家自己喝的隐身药水不动
            player.removeEffect(MobEffects.INVISIBILITY);
        }

        // 速度：和 10 秒前的位置比，几乎没动才算静止
        int current = speedLevel(player);
        net.minecraft.world.phys.Vec3 last = LAST_POS.get(player);
        net.minecraft.world.phys.Vec3 nowPos = player.position();
        boolean still = last != null && last.distanceToSqr(nowPos) < 0.09;
        LAST_POS.put(player, nowPos);
        int next = still ? Math.min(MAX_LEVEL, current + 1) : Math.max(MIN_LEVEL, current - 1);
        setSpeed(player, next);
    }

    public static void clear(ServerPlayer player) {
        AttributeInstance speed = player.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed != null && speed.getModifier(SPEED_ID) != null) {
            speed.removeModifier(SPEED_ID);
        }
        player.removeEffect(MobEffects.DAMAGE_RESISTANCE);
        player.removeEffect(MobEffects.INVISIBILITY);
        INVISIBILITY_ADDED.remove(player.getUUID());
        LAST_POS.remove(player);
    }

    private static int speedLevel(ServerPlayer player) {
        AttributeInstance speed = player.getAttribute(Attributes.MOVEMENT_SPEED);
        AttributeModifier modifier = speed == null ? null : speed.getModifier(SPEED_ID);
        // 修饰符存的是 0.2 * level，不能直接强转（0.2 -> 0 会让等级永远卡在 1）
        return modifier == null ? MIN_LEVEL
                : (int) Math.round(modifier.amount() / SPEED_PER_LEVEL);
    }

    private static void setSpeed(ServerPlayer player, int level) {
        AttributeInstance speed = player.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed == null) {
            return;
        }
        double amount = SPEED_PER_LEVEL * level;
        AttributeModifier old = speed.getModifier(SPEED_ID);
        if (old != null && Math.abs(old.amount() - amount) < 1.0E-4D) {
            return;
        }
        if (old != null) {
            speed.removeModifier(SPEED_ID);
        }
        speed.addPermanentModifier(new AttributeModifier(SPEED_ID, amount,
                AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
    }

    public static int checkTicks() {
        return CHECK_TICKS;
    }

    public static int maxLevel() {
        return MAX_LEVEL;
    }

    public static int minLevel() {
        return MIN_LEVEL;
    }
}
