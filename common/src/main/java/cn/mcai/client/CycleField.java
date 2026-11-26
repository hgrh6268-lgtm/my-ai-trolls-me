package cn.mcai.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * 左右都能翻的循环按钮：左键下一项、右键上一项、滚轮上下翻。
 *
 * <p>原来用的是原版 {@code CycleButton}，它的 {@code onPress()} 只有 +1 这一个方向，
 * 右键也不接；点名切到“温和旁白”之后想切回“毒舌观察者”，只能顺着点一整圈绕回来，
 * 人物预设里还夹着一个“（未选择）”的占位项，绕回来看着像没反应。</p>
 *
 * <p>顺带把当前下标暴露出来：服务端推来新列表时用 {@link #setValues} 原地同步，
 * 不用为了刷新一个下拉去重建整个界面（重建会把输入框焦点和滚动位置一起丢掉）。</p>
 */
public class CycleField<T> extends Button {
    private final Function<T, Component> labeler;
    private final Consumer<T> onChange;
    /** 下标为 -1（未命中任何一项）时显示的文案，null 表示退回第一项。 */
    private final Component noneLabel;
    private List<T> values;
    private int index;

    private CycleField(int x, int y, int width, int height, List<T> values, int index,
                       Function<T, Component> labeler, Component noneLabel,
                       Consumer<T> onChange) {
        super(x, y, width, height, Component.empty(), button -> {
        }, Button.DEFAULT_NARRATION);
        this.labeler = labeler;
        this.onChange = onChange;
        this.noneLabel = noneLabel;
        this.values = values == null ? new ArrayList<>() : new ArrayList<>(values);
        this.index = normalize(index);
        this.updateLabel();
        this.setTooltip(Tooltip.create(
                Component.literal("左键下一项 / 右键上一项，滚轮也能翻")));
    }

    /**
     * @param index     初始下标，可以是 -1（表示“不属于列表里的任何一项”）
     * @param noneLabel 下标为 -1 时显示的文案，例如“预设：自定义”；null 则退回第一项
     */
    public static <T> CycleField<T> create(int x, int y, int width, int height, List<T> values,
                                           int index, Function<T, Component> labeler,
                                           Component noneLabel, Consumer<T> onChange) {
        return new CycleField<>(x, y, width, height, values, index, labeler, noneLabel, onChange);
    }

    /** 换一批候选值，并尽量保持在 {@code rawIndex} 上。 */
    public void setValues(List<T> next, int rawIndex) {
        this.values = next == null ? new ArrayList<>() : new ArrayList<>(next);
        this.index = normalize(rawIndex);
        this.updateLabel();
    }

    public void setSelectedIndex(int rawIndex) {
        this.index = normalize(rawIndex);
        this.updateLabel();
    }

    public T getValue() {
        return this.index < 0 || this.index >= this.values.size() ? null : this.values.get(this.index);
    }

    public int getSelectedIndex() {
        return this.index;
    }

    public List<T> getValues() {
        return List.copyOf(this.values);
    }

    /** 手动翻一格，正数向右、负数向左，两端都是环绕的。 */
    public void cycle(int step) {
        if (this.values.isEmpty() || step == 0) {
            return;
        }
        if (this.index < 0) {
            this.index = step > 0 ? 0 : this.values.size() - 1;
        } else {
            this.index = Math.floorMod(this.index + step, this.values.size());
        }
        this.updateLabel();
        this.onChange.accept(this.values.get(this.index));
    }

    @Override
    public void onPress() {
        this.cycle(1);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (!this.active || !this.visible || (button != 0 && button != 1)) {
            return false;
        }
        if (!this.clicked(mouseX, mouseY)) {
            return false;
        }
        this.playClickSound();
        // 右键（1）往回翻，左键（0）往后翻。
        this.cycle(button == 1 ? -1 : 1);
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (!this.active || !this.visible || scrollY == 0 || !this.isMouseOver(mouseX, mouseY)) {
            return false;
        }
        this.playClickSound();
        this.cycle(scrollY > 0 ? 1 : -1);
        return true;
    }

    private int normalize(int raw) {
        if (this.values.isEmpty()) {
            return -1;
        }
        if (raw < 0 || raw >= this.values.size()) {
            return this.noneLabel == null ? 0 : -1;
        }
        return raw;
    }

    private void updateLabel() {
        Component label;
        if (this.index >= 0 && this.index < this.values.size()) {
            label = this.labeler.apply(this.values.get(this.index));
        } else if (this.noneLabel != null) {
            label = this.noneLabel;
        } else {
            label = Component.literal("—");
        }
        this.setMessage(label);
    }

    private void playClickSound() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft != null) {
            this.playDownSound(minecraft.getSoundManager());
        }
    }
}
