package cn.mcai.item;

import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ArmorMaterial;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * 隐身战甲材质：防御 = 下界合金 +2/件，韧性 4.0。
 *
 * <p>不进原版 ArmorMaterials 注册表，直接用 {@code Holder.direct} 包一个 record，
 * 这样两个加载器都不用碰注册表。贴图走 {@code mcai:stealth} 的透明 layer。</p>
 */
public final class StealthArmorMaterial {

    /** 下界合金 3/8/6/3，这里每件 +2。 */
    public static final int HELMET = 5;
    public static final int CHESTPLATE = 10;
    public static final int LEGGINGS = 8;
    public static final int BOOTS = 5;
    public static final float TOUGHNESS = 4.0F;
    public static final float KNOCKBACK = 0.1F;

    public static final Holder<ArmorMaterial> INSTANCE = Holder.direct(build());

    private StealthArmorMaterial() {
    }

    private static ArmorMaterial build() {
        Map<ArmorItem.Type, Integer> defense = new EnumMap<>(ArmorItem.Type.class);
        defense.put(ArmorItem.Type.HELMET, HELMET);
        defense.put(ArmorItem.Type.CHESTPLATE, CHESTPLATE);
        defense.put(ArmorItem.Type.LEGGINGS, LEGGINGS);
        defense.put(ArmorItem.Type.BOOTS, BOOTS);
        defense.put(ArmorItem.Type.BODY, CHESTPLATE);
        Supplier<Ingredient> repair = () -> Ingredient.of(Items.NETHERITE_INGOT);
        List<ArmorMaterial.Layer> layers = List.of(
                new ArmorMaterial.Layer(ResourceLocation.fromNamespaceAndPath("mcai", "stealth")));
        return new ArmorMaterial(defense, 15, SoundEvents.ARMOR_EQUIP_NETHERITE,
                repair, layers, TOUGHNESS, KNOCKBACK);
    }
}
