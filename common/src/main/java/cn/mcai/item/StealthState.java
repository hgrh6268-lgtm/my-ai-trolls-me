package cn.mcai.item;

import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 隐身木棍 / 隐身战甲的隐身状态。
 *
 * <p>木棍的开关按玩家 UUID 记在内存里（服务端线程），战甲的阶段起点写进护甲自己的
 * NBT（跟着物品走，脱下重穿就是新起点）。AI 侧通过 {@link #isHidden(UUID)} 查询，
 * 客户端渲染通过 {@link #armorAlpha(Player, long)} 查询。</p>
 *
 * <p>战甲时间线：<b>0–5 分钟</b> 完全透明且不被察觉 → <b>5–8 分钟</b> 渐显，
 * 其中 <b>5–6 分钟</b> 肉眼已经在变亮但生物 / AI 仍然发现不了，<b>6–8 分钟</b>
 * 生物能发现 → 8 分钟后恢复成普通外观。</p>
 */
public final class StealthState {

    /** 木棍长按 5 秒切换。 */
    public static final int TOGGLE_TICKS = 100;
    /** 战甲彻底隐身 5 分钟（此段 alpha = 0，且不被任何生物察觉）。 */
    public static final long FULL_HIDE_MS = 5L * 60L * 1000L;
    /** 之后 3 分钟渐显（视觉上从透明到实体）。 */
    public static final long FADE_MS = 3L * 60L * 1000L;
    /**
     * 渐显的头 1 分钟仍然不被生物 / AI 察觉。
     *
     * <p>也就是"看不见"的窗口是 5 + 1 = 6 分钟；第 6 分钟起虽然还没完全显形，
     * 生物已经能发现并追击。视觉渐变到第 8 分钟才结束。</p>
     */
    public static final long UNSEEN_AFTER_FADE_MS = 60L * 1000L;
    /** 渐变档数（真丝滑：按当前毫秒算连续 alpha，档数仅用于提示与自测）。 */
    public static final int FADE_STEPS = 180;

    private static final String KEY_WORN_AT = "mcai.stealth.wornAt";

    /** 隐身中的玩家（木棍开关）。 */
    private static final Set<UUID> HIDDEN = ConcurrentHashMap.newKeySet();
    /** 隐身玩家的名字，供按 subject 入库的事件过滤。 */
    private static final Set<String> HIDDEN_NAMES = ConcurrentHashMap.newKeySet();

    private StealthState() {
    }

    // ------------------------------------------------------------- 木棍开关

    public static boolean isHidden(UUID playerId) {
        return playerId != null && HIDDEN.contains(playerId);
    }

    public static boolean isHidden(Player player) {
        return player != null && isHidden(player.getUUID());
    }

    /** 切换并返回切换后的状态。 */
    public static boolean toggle(UUID playerId, String playerName) {
        if (playerId == null) {
            return false;
        }
        if (HIDDEN.remove(playerId)) {
            if (playerName != null) {
                HIDDEN_NAMES.remove(playerName);
            }
            return false;
        }
        HIDDEN.add(playerId);
        if (playerName != null) {
            HIDDEN_NAMES.add(playerName);
        }
        return true;
    }

    public static void clear(UUID playerId, String playerName) {
        if (playerId != null) {
            HIDDEN.remove(playerId);
        }
        if (playerName != null) {
            HIDDEN_NAMES.remove(playerName);
        }
    }

    public static void clearAll() {
        HIDDEN.clear();
        HIDDEN_NAMES.clear();
    }

    /** 事件主体（玩家名）是否已隐身——GameEventLog 入库前查这个。 */
    public static boolean isHiddenName(String name) {
        return name != null && HIDDEN_NAMES.contains(name);
    }

    // ------------------------------------------------------------- 战甲阶段

    /** 穿上时写入起点（毫秒）。 */
    public static void markWorn(ItemStack armor, long nowMs) {
        if (armor == null || armor.isEmpty()) {
            return;
        }
        CompoundTag tag = armor.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        tag.putLong(KEY_WORN_AT, nowMs);
        armor.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
    }

    /** 脱下时清掉起点。 */
    public static void clearWorn(ItemStack armor) {
        if (armor == null || armor.isEmpty()) {
            return;
        }
        CompoundTag tag = armor.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        tag.remove(KEY_WORN_AT);
        if (tag.isEmpty()) {
            armor.remove(DataComponents.CUSTOM_DATA);
        } else {
            armor.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        }
    }

    public static long wornAt(ItemStack armor) {
        if (armor == null || armor.isEmpty()) {
            return 0L;
        }
        return armor.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY)
                .copyTag().getLong(KEY_WORN_AT);
    }

    /** 战甲是否处于隐身周期（穿上后 8 分钟内）。 */
    public static boolean armorActive(ItemStack armor, long nowMs) {
        long start = wornAt(armor);
        return start > 0L && nowMs - start < FULL_HIDE_MS + FADE_MS;
    }

    /** "完全不被察觉"的窗口：5 分钟全隐 + 渐显头 1 分钟 = 6 分钟。 */
    public static long unseenMs() {
        return FULL_HIDE_MS + UNSEEN_AFTER_FADE_MS;
    }

    /** 当前 alpha：0=全隐，1=实体。真丝滑，按毫秒连续计算。 */
    public static float armorAlpha(ItemStack armor, long nowMs) {
        long start = wornAt(armor);
        if (start <= 0L) {
            return 1.0F;
        }
        long age = nowMs - start;
        if (age < FULL_HIDE_MS) {
            return 0.0F;
        }
        long fade = age - FULL_HIDE_MS;
        if (fade >= FADE_MS) {
            return 1.0F;
        }
        return (float) fade / (float) FADE_MS;
    }

    /** 服务端查询某玩家当前的战甲 alpha（遍历四个护甲槽取最小值）。 */
    public static float armorAlpha(Player player, long nowMs) {
        if (player == null) {
            return 1.0F;
        }
        float alpha = 1.0F;
        for (ItemStack piece : player.getArmorSlots()) {
            if (McItems.isStealthArmor(piece)) {
                alpha = Math.min(alpha, armorAlpha(piece, nowMs));
            }
        }
        return alpha;
    }

    /** 战甲已戴多久（毫秒，取最早穿上的一件）；没穿或没写起点返回 -1。 */
    public static long armorAge(Player player, long nowMs) {
        if (player == null) {
            return -1L;
        }
        long age = -1L;
        for (ItemStack piece : player.getArmorSlots()) {
            if (!McItems.isStealthArmor(piece)) {
                continue;
            }
            long start = wornAt(piece);
            if (start <= 0L) {
                continue;
            }
            long pieceAge = nowMs - start;
            age = age < 0L ? pieceAge : Math.min(age, pieceAge);
        }
        return age;
    }

    /**
     * 战甲是否让玩家不被生物 / AI 察觉：穿上后 6 分钟内为真
     * （5 分钟全隐 + 渐显头 1 分钟）。第 6 分钟起生物能发现玩家，
     * 视觉渐变到第 8 分钟结束。
     */
    public static boolean isArmorUnseen(Player player, long nowMs) {
        long age = armorAge(player, nowMs);
        return age >= 0L && age < unseenMs();
    }

    /** 是否处于"完全透明"阶段（前 5 分钟）；只有这段才需要原版隐身药效。 */
    public static boolean isFullyHiddenByArmor(Player player, long nowMs) {
        if (player == null) {
            return false;
        }
        for (ItemStack piece : player.getArmorSlots()) {
            if (McItems.isStealthArmor(piece) && armorAlpha(piece, nowMs) < 0.01F) {
                return true;
            }
        }
        return false;
    }

    /** 服务端：玩家是否因为木棍或战甲而不可被 AI 感知。 */
    public static boolean unseenByAi(ServerPlayer player, long nowMs) {
        return isHidden(player) || isArmorUnseen(player, nowMs);
    }
}
