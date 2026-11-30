package cn.mcai.item;

import cn.mcai.McAiMod;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.DiggerItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;

/** 压缩木棍系列与遗忘木棍的物品注册。 */
public final class McItems {
    public static final String COMPRESSED_1 = "compressed_stick_1";
    public static final String COMPRESSED_2 = "compressed_stick_2";
    public static final String COMPRESSED_3 = "compressed_stick_3";
    public static final String COMPRESSED_4 = "compressed_stick_4";
    public static final String FORGET_STICK = "forget_stick";
    public static final String FORGET_BLADE = "forget_blade";
    public static final String REFRESH_STICK = "refresh_stick";
    public static final String REFRESH_PICKAXE = "refresh_pickaxe";
    public static final String STEALTH_STICK = "stealth_stick";
    /** 隐身战甲只有一件：胸甲。 */
    public static final String STEALTH_CHESTPLATE = "stealth_chestplate";

    // 注意：不能在这里 new Item(...)。NeoForge 在 mod 构造阶段注册表已冻结，
    // Item 的构造函数会写注册表并抛 "Registry is already frozen"。
    // 因此实例由 register() 里的 Supplier 在加载器合适的时机创建。
    public static Item COMPRESSED_STICK_1;
    public static Item COMPRESSED_STICK_2;
    public static Item COMPRESSED_STICK_3;
    public static Item COMPRESSED_STICK_4;
    public static Item FORGET_STICK_ITEM;
    public static Item FORGET_BLADE_ITEM;
    public static Item REFRESH_STICK_ITEM;
    public static Item REFRESH_PICKAXE_ITEM;
    public static Item STEALTH_STICK_ITEM;
    public static Item STEALTH_CHESTPLATE_ITEM;

    public static final CreativeModeTab GROUP = CreativeModeTab.builder(
            CreativeModeTab.Row.TOP, 0)
            .icon(() -> new ItemStack(FORGET_STICK_ITEM))
            .title(Component.translatable("itemGroup.mcai.items"))
            .displayItems((parameters, output) -> {
                output.accept(COMPRESSED_STICK_1);
                output.accept(COMPRESSED_STICK_2);
                output.accept(COMPRESSED_STICK_3);
                output.accept(COMPRESSED_STICK_4);
                output.accept(FORGET_STICK_ITEM);
                output.accept(FORGET_BLADE_ITEM);
                output.accept(REFRESH_STICK_ITEM);
                output.accept(REFRESH_PICKAXE_ITEM);
                output.accept(STEALTH_STICK_ITEM);
                output.accept(STEALTH_CHESTPLATE_ITEM);
            })
            .build();

    private McItems() {
    }

    /** 物品实例先建好，注册表由加载器写进去（Fabric 直接注册 / NeoForge 走 DeferredRegister）。 */
    public static void register(cn.mcai.platform.Platform platform) {
        platform.registerItem(COMPRESSED_1,
                () -> COMPRESSED_STICK_1 = new Item(new Item.Properties()));
        platform.registerItem(COMPRESSED_2,
                () -> COMPRESSED_STICK_2 = new Item(new Item.Properties().rarity(Rarity.UNCOMMON)));
        platform.registerItem(COMPRESSED_3,
                () -> COMPRESSED_STICK_3 = new Item(new Item.Properties().rarity(Rarity.RARE)));
        platform.registerItem(COMPRESSED_4,
                () -> COMPRESSED_STICK_4 = new Item(new Item.Properties().rarity(Rarity.EPIC)));
        platform.registerItem(FORGET_STICK, () -> FORGET_STICK_ITEM = new ForgetStickItem(
                new Item.Properties().stacksTo(1).rarity(Rarity.EPIC).fireResistant()));
        platform.registerItem(FORGET_BLADE,
                () -> FORGET_BLADE_ITEM = new ForgetBladeItem(ForgetBladeItem.properties()));
        platform.registerItem(REFRESH_STICK, () -> REFRESH_STICK_ITEM = new RefreshStickItem(
                new Item.Properties().stacksTo(1).rarity(Rarity.EPIC).fireResistant()));
        platform.registerItem(REFRESH_PICKAXE, () -> REFRESH_PICKAXE_ITEM = new RefreshPickaxeItem(
                new Item.Properties().rarity(Rarity.EPIC).fireResistant()
                        .attributes(DiggerItem.createAttributes(RefreshTier.INSTANCE, 1.0F, -2.8F))));
        platform.registerItem(STEALTH_STICK, () -> STEALTH_STICK_ITEM = new StealthStickItem(
                new Item.Properties().stacksTo(1).rarity(Rarity.EPIC)));
        platform.registerItem(STEALTH_CHESTPLATE, () -> STEALTH_CHESTPLATE_ITEM = new StealthArmorItem(
                ArmorItem.Type.CHESTPLATE, armorProps()));
        platform.registerCreativeTab("items", GROUP);
        McAiMod.LOGGER.info("Registered {} item(s) and the creative tab", 10);
    }

    private static Item.Properties armorProps() {
        return new Item.Properties().stacksTo(1).rarity(Rarity.EPIC)
                .durability(StealthArmorMaterial.INSTANCE.value()
                        .getDefense(ArmorItem.Type.CHESTPLATE) * 16);
    }

    public static boolean isForgetStick(ItemStack stack) {
        return stack != null && !stack.isEmpty() && stack.getItem() == FORGET_STICK_ITEM;
    }

    public static boolean isForgetBlade(ItemStack stack) {
        return stack != null && !stack.isEmpty() && stack.getItem() == FORGET_BLADE_ITEM;
    }

    public static boolean isRefreshStick(ItemStack stack) {
        return stack != null && !stack.isEmpty() && stack.getItem() == REFRESH_STICK_ITEM;
    }

    public static boolean isRefreshPickaxe(ItemStack stack) {
        return stack != null && !stack.isEmpty() && stack.getItem() == REFRESH_PICKAXE_ITEM;
    }

    /** 手里那件是不是指定种类的刷新物品（恢复仪式用）。 */
    public static boolean isRefresh(ItemStack stack, RecoverRitual.Kind kind) {
        return kind == RecoverRitual.Kind.STICK ? isRefreshStick(stack) : isRefreshPickaxe(stack);
    }

    public static boolean isStealthStick(ItemStack stack) {
        return stack != null && !stack.isEmpty() && stack.getItem() == STEALTH_STICK_ITEM;
    }

    public static boolean isStealthArmor(ItemStack stack) {
        return stack != null && !stack.isEmpty() && stack.getItem() == STEALTH_CHESTPLATE_ITEM;
    }
}
