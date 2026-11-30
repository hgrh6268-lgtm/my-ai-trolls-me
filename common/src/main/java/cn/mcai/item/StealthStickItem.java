package cn.mcai.item;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.Level;

import java.util.List;

/** 隐身木棍：长按右键 5 秒切换隐身，与刷新木棍完全无关。 */
public class StealthStickItem extends Item {

    public StealthStickItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (level.isClientSide) {
            player.startUsingItem(hand);
            return InteractionResultHolder.consume(stack);
        }
        if (player instanceof ServerPlayer serverPlayer) {
            player.startUsingItem(hand);
            StealthToggleRitual.begin(serverPlayer, hand);
        }
        return InteractionResultHolder.consume(stack);
    }

    @Override
    public int getUseDuration(ItemStack stack, LivingEntity entity) {
        return StealthState.TOGGLE_TICKS;
    }

    /**
     * 必须返回一个非 NONE 的动画，否则真人客户端按住右键会立刻结束使用、
     * 蓄力条不出现（机器人反复发包会掩盖这个 bug）。BOW 最贴合"长按蓄力"的手感。
     */
    @Override
    public UseAnim getUseAnimation(ItemStack stack) {
        return UseAnim.BOW;
    }

    @Override
    public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity entity) {
        // 真正的计时在 StealthToggleRitual.tick()，这里只兜底
        return stack;
    }

    @Override
    public void releaseUsing(ItemStack stack, Level level, LivingEntity entity, int timeCharged) {
        if (!level.isClientSide && entity instanceof ServerPlayer player) {
            StealthToggleRitual.cancel(player);
        }
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip,
                                TooltipFlag flag) {
        tooltip.add(Component.translatable("item.mcai.stealth_stick.tip1")
                .withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("item.mcai.stealth_stick.tip2")
                .withStyle(ChatFormatting.DARK_AQUA));
    }
}
