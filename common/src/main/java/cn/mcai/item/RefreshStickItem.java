package cn.mcai.item;

import cn.mcai.McAiMod;
import cn.mcai.session.AiDirector;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

import java.util.List;

/**
 * 刷新木棍：右键一下立刻开一轮裁决（不用等五分钟的时钟）。
 *
 * <p>用一次就进入“耗尽”，不会连点出两轮；要再用得按住右键满 20 秒重新充能。
 * 总使用次数不限——只是每次都要重新充能。</p>
 */
public class RefreshStickItem extends Item {

    public RefreshStickItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        // 刚充能完的 2 秒冷却：这期间既不能再触发裁决，也不能重新举手蓄力，
        // 否则“蓄满 → 松手 → 立刻右键”会连着刷新第二轮。
        if (RefreshState.onCooldown(stack, level)) {
            if (!level.isClientSide && player instanceof ServerPlayer serverPlayer) {
                serverPlayer.connection.send(new net.minecraft.network.protocol.game
                        .ClientboundSetActionBarTextPacket(Component.literal(
                        "刷新木棍冷却中 · 还需 "
                                + RefreshState.cooldownSeconds(stack, level) + " 秒")
                        .withStyle(ChatFormatting.GRAY)));
            }
            return InteractionResultHolder.pass(stack);
        }
        if (level.isClientSide) {
            // 耗尽时要举手，进度条才会走；可用时别举手（那样看起来像在蓄力）
            if (RefreshState.isSpent(stack)) {
                player.startUsingItem(hand);
                return InteractionResultHolder.consume(stack);
            }
            return InteractionResultHolder.success(stack);
        }
        if (!(player instanceof ServerPlayer serverPlayer)) {
            return InteractionResultHolder.pass(stack);
        }
        if (RefreshState.isSpent(stack)) {
            player.startUsingItem(hand);
            RecoverRitual.begin(serverPlayer, hand, RecoverRitual.Kind.STICK);
            return InteractionResultHolder.consume(stack);
        }

        AiDirector director = McAiMod.director();
        if (director == null) {
            serverPlayer.sendSystemMessage(Component.literal("AI 服务尚未启动。"));
            return InteractionResultHolder.fail(stack);
        }
        try {
            director.startNow();
        } catch (IllegalStateException busy) {
            serverPlayer.sendSystemMessage(Component.literal(
                    "【刷新木棍】" + busy.getMessage() + "。这一下不算，木棍还能用。"));
            return InteractionResultHolder.fail(stack);
        }

        RefreshState.setSpent(stack, true);
        ServerLevel serverLevel = (ServerLevel) level;
        serverLevel.playSound(null, player.blockPosition(), SoundEvents.ENDER_EYE_LAUNCH,
                SoundSource.PLAYERS, 0.6F, 1.4F);
        serverLevel.playSound(null, player.blockPosition(), SoundEvents.AMETHYST_BLOCK_CHIME,
                SoundSource.PLAYERS, 0.7F, 1.2F);
        serverLevel.sendParticles(net.minecraft.core.particles.ParticleTypes.END_ROD,
                player.getX(), player.getY() + 1.0, player.getZ(), 30, 0.5, 0.8, 0.5, 0.12);
        serverPlayer.connection.send(new net.minecraft.network.protocol.game
                .ClientboundSetActionBarTextPacket(Component
                .literal("刷新木棍已用尽 · 按住右键 20 秒重新充能")
                .withStyle(ChatFormatting.AQUA)));
        return InteractionResultHolder.success(stack);
    }

    @Override
    public int getUseDuration(ItemStack stack, LivingEntity entity) {
        // 断点续接：只按剩下的时间举手/走进度条
        return RefreshState.remainingCharge(stack);
    }

    @Override
    public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity entity) {
        // 兜底：客户端用满自己的时长也会走这里；真正的计时在 RecoverRitual.tick()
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
        boolean spent = RefreshState.isSpent(stack);
        tooltip.add(Component.translatable("item.mcai.refresh_stick.tip1")
                .withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("item.mcai.refresh_stick.tip2")
                .withStyle(ChatFormatting.DARK_AQUA));
        tooltip.add(Component.translatable(spent
                        ? "item.mcai.refresh_stick.spent" : "item.mcai.refresh_stick.ready")
                .withStyle(spent ? ChatFormatting.RED : ChatFormatting.GREEN));
    }
}
