package cn.mcai.item;

import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;

/**
 * 刷新系列物品的“用掉了几次”，存在物品自己的 NBT 里。
 *
 * <p>不用自定义 {@code DataComponentType}：那要往注册表里加东西，两个加载器各写一遍；
 * 这点状态（一个 bool、一个 int）塞 {@link DataComponents#CUSTOM_DATA} 足够，
 * 跟着物品走，掉地上、放箱子里、跨维度都不会丢。</p>
 */
public final class RefreshState {

    /** 圣镐最多能挖几次矿（挖满锁定）。 */
    public static final int MAX_MINES = 5;
    /** 长按右键恢复所需时长：20 秒。 */
    public static final int HOLD_TICKS = 400;
    /** 圣镐自带的时运等级。 */
    public static final int FORTUNE_LEVEL = 30;
    /** 恢复完成后禁止再次触发/再次蓄力的冷却：2 秒。 */
    public static final int COOLDOWN_TICKS = 40;

    private static final String KEY_SPENT = "mcai.refresh.spent";
    private static final String KEY_USED = "mcai.refresh.used";
    /** 断点蓄力：已经按住的 tick 数，松手不清零，下次接着按。 */
    private static final String KEY_CHARGE = "mcai.refresh.charge";
    /** 冷却截止的世界 tick（绝对时间，不用每 tick 去减）。 */
    private static final String KEY_COOLDOWN = "mcai.refresh.cooldown";

    private RefreshState() {
    }

    // ------------------------------------------------------------------ 木棍

    /** 刷新木棍是不是已经用掉了（要长按恢复才能再用）。 */
    public static boolean isSpent(ItemStack stack) {
        return stack != null && !stack.isEmpty() && tag(stack).getBoolean(KEY_SPENT);
    }

    public static void setSpent(ItemStack stack, boolean spent) {
        if (stack == null || stack.isEmpty()) {
            return;
        }
        CompoundTag tag = tag(stack);
        if (spent) {
            tag.putBoolean(KEY_SPENT, true);
        } else {
            tag.remove(KEY_SPENT);
        }
        save(stack, tag);
    }

    // ------------------------------------------------------------------ 镐

    /** 圣镐已经挖掉几格矿（0–{@link #MAX_MINES}）。 */
    public static int usedCount(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return 0;
        }
        return Math.max(0, Math.min(MAX_MINES, tag(stack).getInt(KEY_USED)));
    }

    public static void setUsedCount(ItemStack stack, int count) {
        if (stack == null || stack.isEmpty()) {
            return;
        }
        CompoundTag tag = tag(stack);
        int clamped = Math.max(0, Math.min(MAX_MINES, count));
        if (clamped == 0) {
            tag.remove(KEY_USED);
        } else {
            tag.putInt(KEY_USED, clamped);
        }
        save(stack, tag);
    }

    /** 还剩几次。 */
    public static int remaining(ItemStack stack) {
        return Math.max(0, MAX_MINES - usedCount(stack));
    }

    /** 挖矿功能是不是锁住了（5 次用完）。 */
    public static boolean isLocked(ItemStack stack) {
        return usedCount(stack) >= MAX_MINES;
    }

    // --------------------------------------------------------------- 断点蓄力

    /** 已经蓄了多少 tick（0–{@link #HOLD_TICKS}）。 */
    public static int charge(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return 0;
        }
        return Math.max(0, Math.min(HOLD_TICKS, tag(stack).getInt(KEY_CHARGE)));
    }

    public static void setCharge(ItemStack stack, int ticks) {
        if (stack == null || stack.isEmpty()) {
            return;
        }
        CompoundTag tag = tag(stack);
        int clamped = Math.max(0, Math.min(HOLD_TICKS, ticks));
        if (clamped == 0) {
            tag.remove(KEY_CHARGE);
        } else {
            tag.putInt(KEY_CHARGE, clamped);
        }
        save(stack, tag);
    }

    /** 这一段还得按多少 tick 才满（客户端进度条也用它）。 */
    public static int remainingCharge(ItemStack stack) {
        return Math.max(1, HOLD_TICKS - charge(stack));
    }

    // ------------------------------------------------------------------ 冷却

    /** 恢复完成：接下来 {@link #COOLDOWN_TICKS} tick 内不允许再触发或再蓄力。 */
    public static void beginCooldown(ItemStack stack, Level level) {
        if (stack == null || stack.isEmpty() || level == null) {
            return;
        }
        CompoundTag tag = tag(stack);
        tag.putLong(KEY_COOLDOWN, level.getGameTime() + COOLDOWN_TICKS);
        save(stack, tag);
    }

    /** 还在冷却里吗。用世界时间比较，掉线重进也不会“刷新”出可用状态。 */
    public static boolean onCooldown(ItemStack stack, Level level) {
        return stack != null && !stack.isEmpty() && level != null
                && tag(stack).getLong(KEY_COOLDOWN) > level.getGameTime();
    }

    /** 冷却还剩多少秒（向上取整，给提示用）。 */
    public static int cooldownSeconds(ItemStack stack, Level level) {
        if (stack == null || stack.isEmpty() || level == null) {
            return 0;
        }
        long left = tag(stack).getLong(KEY_COOLDOWN) - level.getGameTime();
        return left <= 0 ? 0 : (int) ((left + 19) / 20);
    }

    // ------------------------------------------------------------------ 内部

    private static CompoundTag tag(ItemStack stack) {
        return stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
    }

    private static void save(ItemStack stack, CompoundTag tag) {
        if (tag.isEmpty()) {
            stack.remove(DataComponents.CUSTOM_DATA);
        } else {
            stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        }
    }
}
