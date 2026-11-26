package cn.mcai.item;

import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.item.Tiers;
import net.minecraft.world.item.component.ItemLore;

import java.util.List;

/**
 * 遗忘之刃：任意一柄剑 + 一根遗忘木棍熔铸成的武器。
 *
 * <p>基础材质取下界合金（耐久 2031、附魔性最好），攻击伤害在下界合金剑基础上
 * 再 {@link #EXTRA_DAMAGE} 点，因此主手总伤害是 1 + 7 + 10 = 18。
 * 命中时由 {@link ForgetStun} 让目标失神 3 秒。</p>
 */
public class ForgetBladeItem extends SwordItem {
    /** 相对下界合金剑额外增加的伤害。 */
    public static final int EXTRA_DAMAGE = 10;
    /** 主手时显示的伤害数值（原版 1 点基础 + 下界合金 7 + 额外的 10）。 */
    public static final int DISPLAY_DAMAGE = 3 + EXTRA_DAMAGE;

    public ForgetBladeItem(Item.Properties properties) {
        super(Tiers.NETHERITE, properties);
    }

    public static Item.Properties properties() {
        return new Item.Properties()
                .stacksTo(1)
                .rarity(Rarity.EPIC)
                .fireResistant()
                .component(DataComponents.LORE, new ItemLore(List.of(
                        Component.literal("命中：目标低头转圈 3 秒，无法移动、无法攻击")
                                .withStyle(ChatFormatting.LIGHT_PURPLE),
                        Component.literal("连玩家也会被拖进这片空白")
                                .withStyle(ChatFormatting.DARK_PURPLE),
                        Component.literal("由一柄剑与一根遗忘木棍熔铸而成")
                                .withStyle(ChatFormatting.DARK_GRAY))))
                .attributes(SwordItem.createAttributes(Tiers.NETHERITE, DISPLAY_DAMAGE, -2.4F));
    }
}
