package cn.mcai.item;

import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

import java.util.List;

/**
 * 隐身战甲：穿上即开始 5 分钟彻底隐身 + 3 分钟渐变恢复，脱下重穿刷新。
 *
 * <p>抗性 II 在 {@link #inventoryTick} 里懒续期（常驻），战甲起点写进自己的 NBT。</p>
 */
public class StealthArmorItem extends ArmorItem {

    public StealthArmorItem(Type type, Properties properties) {
        super(StealthArmorMaterial.INSTANCE, type, properties);
    }

    @Override
    public void inventoryTick(ItemStack stack, Level level, Entity entity, int slot, boolean selected) {
        if (level.isClientSide || !(entity instanceof Player player)) {
            return;
        }
        boolean worn = player.getInventory().armor.contains(stack);
        if (!worn) {
            if (StealthState.wornAt(stack) != 0L) {
                StealthState.clearWorn(stack);
            }
            return;
        }
        if (StealthState.wornAt(stack) == 0L) {
            StealthState.markWorn(stack, System.currentTimeMillis());
            if (entity instanceof ServerPlayer serverPlayer) {
                serverPlayer.connection.send(new net.minecraft.network.protocol.game
                        .ClientboundSetActionBarTextPacket(Component.literal(
                        "隐身战甲已启动 · 5 分钟彻底隐身，随后 3 分钟恢复")
                        .withStyle(ChatFormatting.DARK_PURPLE)));
            }
        }
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip,
                                TooltipFlag flag) {
        tooltip.add(Component.translatable("item.mcai.stealth_armor.tip1")
                .withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("item.mcai.stealth_armor.tip2")
                .withStyle(ChatFormatting.DARK_AQUA));
    }
}
