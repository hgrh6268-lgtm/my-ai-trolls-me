package cn.mcai.item;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.Tier;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.level.block.Block;

/**
 * 刷新圣镐专用的工具等级。
 *
 * <p>1.21 没有数字化的“挖掘等级”，等级靠 {@code needs_*_tool} 方块标签和
 * {@code incorrect_for_*_tool} 标签表达。这里给一个空的 incorrect 标签，
 * 于是下界合金能挖的它都能挖，而且在规则上再高两级（等级记为 6，下界合金是 4）。
 * 挖掘速度 11.0F，同样比下界合金的 9.0F 高两级。</p>
 */
public enum RefreshTier implements Tier {
    INSTANCE;

    /** 文档口径：下界合金 4 + 2。 */
    public static final int MINING_LEVEL = 6;
    /** 下界合金 9.0F + 2。 */
    public static final float MINE_SPEED = 11.0F;

    /** 空标签：没有任何方块会“降低挖掘速度/不掉落”。 */
    private static final TagKey<Block> INCORRECT_FOR_REFRESH = TagKey.create(
            Registries.BLOCK,
            ResourceLocation.fromNamespaceAndPath("mcai", "incorrect_for_refresh_tool"));

    @Override
    public int getUses() {
        // 实际使用次数由 RefreshState 的 5 次上限控制，耐久只是兜底，别先坏掉
        return 9999;
    }

    @Override
    public float getSpeed() {
        return MINE_SPEED;
    }

    @Override
    public float getAttackDamageBonus() {
        return 3.0F;
    }

    @Override
    public TagKey<Block> getIncorrectBlocksForDrops() {
        return INCORRECT_FOR_REFRESH;
    }

    @Override
    public int getEnchantmentValue() {
        return 20;
    }

    @Override
    public Ingredient getRepairIngredient() {
        return Ingredient.of(Items.NETHERITE_INGOT);
    }
}
