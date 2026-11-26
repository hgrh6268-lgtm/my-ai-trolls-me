package cn.mcai.item;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

import java.util.List;

/**
 * 遗忘木棍：右键一下只是威慑（极致痛苦），按住右键满 5 秒才抹除界灵记忆。
 *
 * <p>一次性道具，只有长按真正生效时才消耗一根（创造模式不消耗）。
 * 轻点或中途松手都不掉耐久、不消耗物品。</p>
 */
public class ForgetStickItem extends Item {

    public ForgetStickItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (level.isClientSide) {
            // 客户端也要进入使用状态，手才会保持举起、进度条才会走
            player.startUsingItem(hand);
            return InteractionResultHolder.consume(stack);
        }
        if (!ForgetRitual.begin(player, hand)) {
            return InteractionResultHolder.fail(stack);
        }
        player.startUsingItem(hand);
        return InteractionResultHolder.consume(stack);
    }

    @Override
    public int getUseDuration(ItemStack stack, LivingEntity entity) {
        return ForgetRitual.HOLD_TICKS;
    }

    @Override
    public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity entity) {
        // 兜底：客户端用满自己的时长也会走这里；真正计时在 ForgetRitual.tick()，
        // 那里已经 remove 过 ACTIVE 的话这里就是空操作，不会重复抹除。
        if (!level.isClientSide && entity instanceof ServerPlayer player
                && ForgetRitual.isActive(player)) {
            ForgetRitual.complete(player);
        }
        return stack;
    }

    @Override
    public void releaseUsing(ItemStack stack, Level level, LivingEntity entity, int timeCharged) {
        // 提前松手：只取消，不动记忆也不动物品
        if (!level.isClientSide && entity instanceof ServerPlayer player) {
            ForgetRitual.cancel(player);
        }
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip,
                                TooltipFlag flag) {
        tooltip.add(Component.translatable("item.mcai.forget_stick.tip1")
                .withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("item.mcai.forget_stick.tip2")
                .withStyle(ChatFormatting.DARK_PURPLE));
    }
}
