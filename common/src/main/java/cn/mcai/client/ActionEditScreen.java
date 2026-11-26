package cn.mcai.client;

import cn.mcai.platform.ClientNet;
import cn.mcai.network.ActionAdminPayload;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * 新增/编辑一条指令：表单填基本信息，参数用 JSON 文本框（按执行器校验由服务端完成）。
 *
 * <p>布局和主面板一致：左侧常驻标签，行高按窗口高度自适应；
 * 下拉框显示中文值（善意/中性/恶意、单人/全体），不再暴露 good / SINGLE 这类枚举名。</p>
 */
public class ActionEditScreen extends Screen {
    private static final Pattern ID = Pattern.compile("[a-z0-9_]{2,40}");
    private static final int FIELD_H = 18;
    private static final int BTN_H = 20;
    private static final int GAP = 6;
    private static final String[] EXECUTORS = {
            "GIVE", "EFFECT", "DROP_EQUIPMENT", "SCATTER_INVENTORY", "SHUFFLE_INVENTORY",
            "TELEPORT", "SUMMON", "XP", "HEAL", "FEED", "REPAIR", "SOUND", "ANNOUNCE",
            "WEATHER", "TIME", "ATTRIBUTE", "CONTROLS", "VELOCITY", "FIREWORK", "KILL",
            "TITLE", "HURT", "TELEPORT_RANDOM", "MOUNT", "PARTICLE", "DROP_ITEMS",
            "SUMMON_PET", "TRANSFORM_ITEM", "BOSSBAR", "RANDOM_EFFECT"};

    private final Screen parent;
    private final ActionLibraryScreen.Entry original;
    private final boolean canEdit;
    private final boolean creating;

    private String id;
    private String title;
    private String description;
    private String alignment;
    private String targetMode;
    private String executor;
    private String parameters;
    private boolean enabled;
    private String status = "";

    private int x;
    private int contentWidth;
    private int rowH;
    private int top;
    private int paramsTop;

    public ActionEditScreen(Screen parent, ActionLibraryScreen.Entry original, boolean canEdit) {
        super(Component.literal(original == null ? "新增指令" : "编辑指令"));
        this.parent = parent;
        this.original = original;
        this.canEdit = canEdit;
        this.creating = original == null;
        this.id = original == null ? "" : original.id();
        this.title = original == null ? "" : original.title();
        this.description = original == null ? "" : original.description();
        this.alignment = original == null ? "neutral" : original.alignment();
        this.targetMode = original == null ? "SINGLE" : original.targetMode();
        this.executor = original == null ? "GIVE" : original.executor();
        this.parameters = original == null ? "{\n  \"item\": \"minecraft:bread\",\n  \"count\": 1\n}"
                : original.parameters();
        this.enabled = original == null || original.enabled();
    }

    private boolean locked() {
        return !canEdit || (original != null && !original.custom());
    }

    @Override
    protected void init() {
        this.contentWidth = Math.min(560, Math.max(230, this.width - 20));
        this.x = Math.max(6, (this.width - this.contentWidth) / 2);
        this.top = 38;
        int bottom = this.height - 24;
        // 4 行表单 + 参数框 + 底部按钮；行高按窗口压缩，参数框吃掉剩下的高度
        this.rowH = Math.max(20, Math.min(22, (bottom - 38 - 40) / 4));
        this.paramsTop = this.top + this.rowH * 4 + 12;

        EditBox idBox = field(this.id, "id：小写字母/数字/下划线，2–40 位", rowY(0), this.contentWidth,
                "id", value -> this.id = value, this.creating);
        this.addRenderableWidget(idBox);

        this.addRenderableWidget(field(this.title, "AI 在卡面上看到的标题，≤40 字", rowY(1),
                this.contentWidth, "标题", value -> this.title = value, !locked()));

        this.addRenderableWidget(field(this.description, "AI 读到的效果说明，≤200 字", rowY(2),
                this.contentWidth, "描述", value -> this.description = value, !locked()));

        int columnW = (this.contentWidth - GAP * 2) / 3;
        this.addRenderableWidget(choice("倾向", rowY(3), this.x, columnW,
                new String[]{"good", "neutral", "bad"}, this.alignment,
                ActionEditScreen::alignmentLabel, value -> this.alignment = value));
        this.addRenderableWidget(choice("目标", rowY(3), this.x + columnW + GAP, columnW,
                new String[]{"SINGLE", "ALL", "SINGLE_OR_ALL"}, this.targetMode,
                ActionEditScreen::targetLabel, value -> this.targetMode = value));
        this.addRenderableWidget(choice("执行器", rowY(3), this.x + (columnW + GAP) * 2, columnW,
                EXECUTORS, this.executor,
                value -> ActionLibraryScreen.executorLabel(value), value -> {
                    this.executor = value;
                    this.status = "模板：" + templateFor(value);
                }));

        int paramsHeight = Math.max(28, bottom - 6 - this.paramsTop);
        MultiLineEditBox params = new MultiLineEditBox(this.font, this.x, this.paramsTop,
                this.contentWidth, paramsHeight, Component.literal("参数 JSON"),
                Component.literal("按执行器填写，例如 {\"count\": 3}"));
        params.setCharacterLimit(2000);
        params.setValue(this.parameters);
        params.setValueListener(value -> this.parameters = value);
        params.active = !locked();
        this.addRenderableWidget(params);

        boolean hasRemove = original != null && !creating;
        int buttonW = hasRemove ? (this.contentWidth - GAP * 2) / 3 : (this.contentWidth - GAP) / 2;
        int bx = this.x;
        if (hasRemove) {
            Button remove = Button.builder(
                            Component.literal(original.custom() ? "删除" : (original.enabled()
                                    ? "停用" : "启用")),
                            b -> this.removeOrToggle())
                    .bounds(bx, bottom, buttonW, BTN_H).build();
            remove.active = canEdit;
            this.addRenderableWidget(remove);
            bx += buttonW + GAP;
        }

        Button save = Button.builder(
                        Component.literal(creating ? "保存新指令" : "保存修改"), b -> this.save())
                .bounds(bx, bottom, buttonW, BTN_H).build();
        save.active = !locked();
        this.addRenderableWidget(save);

        this.addRenderableWidget(Button.builder(Component.literal("取消"), b -> this.onClose())
                .bounds(bx + buttonW + GAP, bottom, buttonW, BTN_H).build());
    }

    private int rowY(int row) {
        return this.top + row * this.rowH;
    }

    private EditBox field(String value, String hint, int y, int width, String label,
                          java.util.function.Consumer<String> setter, boolean editable) {
        int labelW = labelWidth(width);
        int boxX = this.x + labelW + 4;
        EditBox box = new EditBox(this.font, boxX, y, width - labelW - 4, FIELD_H,
                Component.literal(label));
        box.setMaxLength(240);
        box.setValue(value == null ? "" : value);
        box.setHint(Component.literal(hint));
        box.setResponder(setter);
        box.setEditable(editable);
        return box;
    }

    private int labelWidth(int columnW) {
        return Math.min(48, Math.max(34, columnW / 8));
    }

    private CycleButton<String> choice(String label, int y, int x, int width, String[] values,
                                       String current, java.util.function.Function<String, String> text,
                                       java.util.function.Consumer<String> setter) {
        CycleButton<String> button = CycleButton
                .builder((String value) -> Component.literal(label + "：" + text.apply(value)))
                .withValues(values)
                .withInitialValue(current == null || current.isBlank() ? values[0] : current)
                .create(x, y, width, BTN_H, Component.literal(label),
                        (b, value) -> setter.accept(value));
        button.active = !locked();
        return button;
    }

    private static String alignmentLabel(String value) {
        return switch (value == null ? "" : value.toLowerCase(Locale.ROOT)) {
            case "good" -> "善意";
            case "bad" -> "恶意";
            default -> "中性";
        };
    }

    private static String targetLabel(String value) {
        return switch (value == null ? "" : value) {
            case "ALL" -> "全体";
            case "SINGLE_OR_ALL" -> "单人/全体";
            default -> "单人";
        };
    }

    /** 换执行器时顺手给个参数模板，省得对着空 JSON 发呆。 */
    private static String templateFor(String executor) {
        return switch (executor == null ? "" : executor) {
            case "GIVE" -> "{\"item\":\"minecraft:bread\",\"count\":3}";
            case "EFFECT" -> "{\"effect\":\"minecraft:speed\",\"durationSeconds\":20,\"amplifier\":1}";
            case "XP" -> "{\"levels\":5}";
            case "SUMMON" -> "{\"entity\":\"minecraft:zombie\",\"count\":1}";
            case "HURT" -> "{\"amount\":4}";
            case "TELEPORT" -> "{\"mode\":\"spawn\"}";
            case "WEATHER" -> "{\"weather\":\"rain\",\"seconds\":300}";
            case "MOUNT" -> "{\"entity\":\"minecraft:wither\",\"gentle\":true,\"seconds\":60}";
            default -> "{}";
        };
    }

    private void save() {
        if (locked()) {
            return;
        }
        String cleanId = this.id == null ? "" : this.id.strip().toLowerCase(Locale.ROOT);
        if (!ID.matcher(cleanId).matches()) {
            this.status = "id 只能用小写字母、数字、下划线，长度 2–40";
            return;
        }
        if (this.title == null || this.title.isBlank()) {
            this.status = "标题不能为空";
            return;
        }
        JsonObject params;
        try {
            params = JsonParser.parseString(this.parameters == null || this.parameters.isBlank()
                    ? "{}" : this.parameters).getAsJsonObject();
        } catch (RuntimeException e) {
            this.status = "参数 JSON 格式错误：" + e.getMessage();
            return;
        }
        JsonObject o = new JsonObject();
        o.addProperty("id", cleanId);
        o.addProperty("title", this.title.strip());
        o.addProperty("description", this.description == null ? "" : this.description.strip());
        o.addProperty("alignment", this.alignment);
        o.addProperty("targetMode", this.targetMode);
        o.addProperty("executor", this.executor);
        o.add("parameters", params);
        o.addProperty("enabled", this.enabled);
        ClientNet.send(new ActionAdminPayload("save", cleanId, o.toString(), this.enabled));
        this.onClose();
    }

    private void removeOrToggle() {
        if (original == null) {
            return;
        }
        if (original.custom()) {
            ClientNet.send(new ActionAdminPayload("delete", original.id(), "", false));
        } else {
            ClientNet.send(new ActionAdminPayload("toggle", original.id(), "",
                    !original.enabled()));
        }
        this.onClose();
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        graphics.drawCenteredString(this.font, this.title, this.width / 2, 10, 0xFFEDF2FA);
        if (this.status.isBlank()) {
            graphics.drawString(this.font,
                    this.locked() ? "内置指令只读：可以启停，但不能改内容"
                            : "保存后立即生效，写入 config/mcai-actions.json",
                    this.x, 26, this.locked() ? 0xFFFFA0A0 : 0xFF8FA0B5);
        }

        graphics.drawString(this.font, "id", this.x, rowY(0) + 5, 0xFFB9C7D8);
        graphics.drawString(this.font, "标题", this.x, rowY(1) + 5, 0xFFB9C7D8);
        graphics.drawString(this.font, "描述", this.x, rowY(2) + 5, 0xFFB9C7D8);

        graphics.drawString(this.font, "参数 JSON", this.x, this.paramsTop - 11, 0xFFB9C7D8);
        graphics.drawString(this.font, "提示：" + templateFor(this.executor),
                this.x + this.contentWidth - this.font.width("提示：" + templateFor(this.executor)),
                this.paramsTop - 11, 0xFF6E7787);

        if (!status.isBlank()) {
            // 校验失败时把原因顶到标题下面，避免和参数框抢位置
            graphics.drawString(this.font, ClientAiStatus.trim(status, 90), this.x, 26,
                    0xFFFFD166);
        }
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(graphics, mouseX, mouseY, partialTick);
        graphics.fill(this.x - 8, 4, this.x + this.contentWidth + 8, this.height - 4, 0xA00B0D12);
        graphics.fill(this.x - 8, 4, this.x + this.contentWidth + 8, 5, 0xFF3C4A5E);
    }

    @Override
    public void onClose() {
        this.minecraft.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
