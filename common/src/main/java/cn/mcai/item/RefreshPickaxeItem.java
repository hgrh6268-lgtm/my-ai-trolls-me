package cn.mcai.item;

import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.PickaxeItem;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.Level;

import java.util.List;

/**
 * 刷新圣镐：一把自带时运 X 的强力镐，挖掘等级与速度都比下界合金高两级。
 *
 * <p>挖掉**任何方块**，都会在**原处重新生成同一个方块**（掉落照常，所以越挖越多；
 * 这也是它的副作用：拆建筑、挖泥土、挖玻璃都会还原，只有掉落物留下），
 * 但每把镐只能这样挖 5 格；第 5 格之后整个挖掘功能锁定（连石头也挖不动），
 * 得按住右键满 20 秒才能恢复 5 次。</p>
 *
 * <p>时运不是写在注册属性里（那样要拿到注册表里的 {@code Holder}），
 * 而是进背包第一 tick 懒绑一次：{@link #inventoryTick} 见到没有附魔就补上时运 10。</p>
 */
public class RefreshPickaxeItem extends PickaxeItem {

    public RefreshPickaxeItem(Properties properties) {
        super(RefreshTier.INSTANCE, properties);
    }

    @Override
    public void inventoryTick(ItemStack stack, Level level, Entity entity, int slot, boolean selected) {
        if (level.isClientSide || !(level instanceof ServerLevel server)) {
            return;
        }
        if (!stack.getOrDefault(DataComponents.ENCHANTMENTS, ItemEnchantments.EMPTY).isEmpty()) {
            return;
        }
        // 第一次进世界/背包：补上时运 10。被砂轮洗掉也会在下一 tick 补回来。
        EnchantmentHelper.updateEnchantments(stack, mutable -> mutable.set(
                server.registryAccess().registryOrThrow(Registries.ENCHANTMENT)
                        .getHolderOrThrow(Enchantments.FORTUNE),
                RefreshState.FORTUNE_LEVEL));
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        // 恢复完成后 2 秒冷却，避免刚松手就被下一次右键卷进连续操作
        if (RefreshState.onCooldown(stack, level)) {
            return InteractionResultHolder.pass(stack);
        }
        if (!RefreshState.isLocked(stack)) {
            // 没锁定时右键不做事，免得和“拿镐子右键方块”打架
            return InteractionResultHolder.pass(stack);
        }
        if (level.isClientSide) {
            player.startUsingItem(hand);
            return InteractionResultHolder.consume(stack);
        }
        if (!(player instanceof ServerPlayer serverPlayer)) {
            return InteractionResultHolder.pass(stack);
        }
        player.startUsingItem(hand);
        RecoverRitual.begin(serverPlayer, hand, RecoverRitual.Kind.PICKAXE);
        return InteractionResultHolder.consume(stack);
    }

    @Override
    public int getUseDuration(ItemStack stack, LivingEntity entity) {
        // 断点续接：只按剩下的时间举手/走进度条
        return RefreshState.remainingCharge(stack);
    }

    @Override
    public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity entity) {
        if (!level.isClientSide && entity instanceof ServerPlayer player
                && RecoverRitual.isActive(player)) {
            RecoverRitual.complete(player);
        }
        return stack;
    }

    @Override
    public void releaseUsing(ItemStack stack, Level level, LivingEntity entity, int timeCharged) {
        if (!level.isClientSide && entity instanceof ServerPlayer player) {
            RecoverRitual.cancel(player);
        }
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip,
                                TooltipFlag flag) {
        tooltip.add(Component.translatable("item.mcai.refresh_pickaxe.tip1")
                .withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("item.mcai.refresh_pickaxe.tip2")
                .withStyle(ChatFormatting.GRAY));
        int remaining = RefreshState.remaining(stack);
        tooltip.add(Component.translatable("item.mcai.refresh_pickaxe.remaining",
                        remaining, RefreshState.MAX_MINES)
                .withStyle(remaining == 0 ? ChatFormatting.RED : ChatFormatting.AQUA));
        if (remaining == 0) {
            tooltip.add(Component.translatable("item.mcai.refresh_pickaxe.locked")
                    .withStyle(ChatFormatting.DARK_RED));
        }
    }
}
