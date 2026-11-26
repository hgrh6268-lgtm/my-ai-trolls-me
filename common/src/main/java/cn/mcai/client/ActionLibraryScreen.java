package cn.mcai.client;

import cn.mcai.platform.ClientNet;
import cn.mcai.network.ActionAdminPayload;
import cn.mcai.network.ActionListPayload;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 指令库（O 面板的二级界面）：分类、搜索、滚动、启停、新增/编辑自定义指令。
 *
 * <p>清单由服务端下发（{@link ActionListPayload}），这里只负责展示与提交；
 * 真正的校验、持久化、参与抽卡都在服务端。</p>
 *
 * <p>列表是自绘的，不再每敲一个字就重建控件——之前用按钮拼列表，
 * 搜索框的 responder 里 clearWidgets() + init() 会把焦点一起清掉，
 * 结果只能输入一个字符。</p>
 */
public class ActionLibraryScreen extends Screen {
    private static final int ROW_H = 16;
    private static final int SEARCH_H = 18;
    private static final int CAT_H = 16;
    private static final int BTN_H = 20;

    private static ActionListPayload latest;

    private final Screen parent;
    private final List<Entry> all = new ArrayList<>();
    private final List<Entry> filtered = new ArrayList<>();
    private final boolean canEdit;

    private Category category = Category.ALL;
    private String query = "";
    private String status = "读取中…";
    private int total;
    private int enabledCount;

    private int contentX;
    private int contentWidth;
    private int listTop;
    private int listBottom;
    private int rows;
    private int scroll;
    private String selectedId = "";
    private String lastClickId = "";
    private long lastClickAt;
    private boolean draggingBar;
    private int barX;
    private int barTop;
    private int barHeight;

    private EditBox search;

    /** 分类标签页：按倾向分，外加“自定义”。 */
    private enum Category {
        ALL("全部"),
        GOOD("好事"),
        NEUTRAL("中性"),
        BAD("坏事"),
        CUSTOM("自定义");

        private final String label;

        Category(String label) {
            this.label = label;
        }

        boolean accepts(Entry entry) {
            return switch (this) {
                case ALL -> true;
                case GOOD -> entry.good();
                case BAD -> entry.bad();
                case NEUTRAL -> !entry.good() && !entry.bad();
                case CUSTOM -> entry.custom();
            };
        }
    }

    public ActionLibraryScreen(Screen parent, boolean canEdit) {
        this(parent, canEdit, cn.mcai.config.McAiConfig.DEFAULT_NAME);
    }

    public ActionLibraryScreen(Screen parent, boolean canEdit, String aiName) {
        super(Component.literal((aiName == null || aiName.isBlank()
                ? cn.mcai.config.McAiConfig.DEFAULT_NAME : aiName) + " · 指令库"));
        this.parent = parent;
        this.canEdit = canEdit;
        if (latest != null) {
            applyJson(latest);
        }
    }

    /** 客户端收到清单时调用：只更新数据，不动控件，免得把正在输入的焦点弄丢。 */
    public static void accept(ActionListPayload payload) {
        latest = payload;
        if (net.minecraft.client.Minecraft.getInstance().screen
                instanceof ActionLibraryScreen screen) {
            screen.applyJson(payload);
        }
    }

    private void applyJson(ActionListPayload payload) {
        all.clear();
        try {
            JsonArray array = JsonParser.parseString(payload.json()).getAsJsonArray();
            for (JsonElement element : array) {
                JsonObject o = element.getAsJsonObject();
                all.add(new Entry(
                        str(o, "id"), str(o, "title"), str(o, "description"),
                        str(o, "alignment"), str(o, "targetMode"), str(o, "executor"),
                        bool(o, "enabled"), bool(o, "custom"),
                        o.has("parameters") ? o.get("parameters").toString() : "{}"));
            }
            this.total = payload.total();
            this.enabledCount = payload.enabled();
            this.status = "共 " + total + " 条，可用 " + enabledCount + " 条";
        } catch (RuntimeException e) {
            this.status = "清单解析失败：" + e.getMessage();
        }
        int keep = this.scroll;
        refilter();
        this.scroll = keep;
        clampScroll();
    }

    private void refilter() {
        filtered.clear();
        String needle = query.strip().toLowerCase(Locale.ROOT);
        for (Entry entry : all) {
            if (!category.accepts(entry)) {
                continue;
            }
            if (needle.isEmpty()
                    || entry.id().toLowerCase(Locale.ROOT).contains(needle)
                    || entry.title().toLowerCase(Locale.ROOT).contains(needle)
                    || entry.description().toLowerCase(Locale.ROOT).contains(needle)
                    || entry.executor().toLowerCase(Locale.ROOT).contains(needle)) {
                filtered.add(entry);
            }
        }
        this.scroll = 0;
        clampScroll();
    }

    private void clampScroll() {
        int max = Math.max(0, filtered.size() - Math.max(1, rows));
        if (scroll > max) {
            scroll = max;
        }
        if (scroll < 0) {
            scroll = 0;
        }
    }

    @Override
    protected void init() {
        this.contentWidth = Math.min(620, Math.max(230, this.width - 20));
        this.contentX = Math.max(6, (this.width - contentWidth) / 2);

        this.search = new EditBox(this.font, this.contentX, 24, this.contentWidth - 80,
                SEARCH_H, Component.literal("搜索"));
        this.search.setMaxLength(60);
        this.search.setValue(query);
        this.search.setHint(Component.literal("搜索：id / 标题 / 描述 / 执行器"));
        this.search.setResponder(value -> {
            this.query = value;
            refilter();
        });
        this.addRenderableWidget(this.search);

        Button back = Button.builder(Component.literal("返回面板"), b -> this.onClose())
                .bounds(this.contentX + this.contentWidth - 74, 24, 74, SEARCH_H).build();
        this.addRenderableWidget(back);

        int tabCount = Category.values().length;
        int tabW = (this.contentWidth - 4 * (tabCount - 1)) / tabCount;
        for (int i = 0; i < tabCount; i++) {
            Category value = Category.values()[i];
            // 窄窗口只显示分类名，数量放到下方统计行，避免标签挤出按钮
            String label = tabW < 58 ? value.label : value.label + " " + countOf(value);
            Button tab = Button.builder(
                            Component.literal((category == value ? "◆ " : "") + label),
                            b -> {
                                this.category = value;
                                refilter();
                                this.rebuildWidgets();
                            })
                    .bounds(this.contentX + i * (tabW + 4), 46, tabW, CAT_H)
                    .build();
            this.addRenderableWidget(tab);
        }

        int bottom = this.height - 22;
        int buttonW = (this.contentWidth - 18) / 4;
        this.listTop = 46 + CAT_H + 4;
        this.listBottom = bottom - 12;
        this.rows = Math.max(1, (this.listBottom - this.listTop) / ROW_H);
        clampScroll();

        Button edit = Button.builder(Component.literal("编辑选中"),
                        b -> this.openEditor(selected()))
                .bounds(this.contentX, bottom, buttonW, BTN_H).build();
        edit.active = canEdit && selected() != null;
        this.addRenderableWidget(edit);

        Button toggle = Button.builder(
                        Component.literal(selected() == null ? "启停"
                                : (selected().enabled() ? "停用选中" : "启用选中")),
                        b -> this.toggle(selected()))
                .bounds(this.contentX + buttonW + 6, bottom, buttonW, BTN_H).build();
        toggle.active = canEdit && selected() != null;
        this.addRenderableWidget(toggle);

        Button add = Button.builder(Component.literal("新增指令"),
                        b -> this.minecraft.setScreen(new ActionEditScreen(this, null, canEdit)))
                .bounds(this.contentX + (buttonW + 6) * 2, bottom, buttonW, BTN_H).build();
        add.active = canEdit;
        this.addRenderableWidget(add);

        this.addRenderableWidget(Button.builder(Component.literal("重载清单"), b -> {
            ClientNet.send(new ActionAdminPayload("reload", "", "", false));
            this.status = "正在重载指令库…";
        }).bounds(this.contentX + (buttonW + 6) * 3, bottom, buttonW, BTN_H).build());
    }

    private int countOf(Category value) {
        int count = 0;
        for (Entry entry : all) {
            if (value.accepts(entry)) {
                count++;
            }
        }
        return count;
    }

    private Entry selected() {
        for (Entry entry : filtered) {
            if (entry.id().equals(selectedId)) {
                return entry;
            }
        }
        return null;
    }

    private void openEditor(Entry entry) {
        if (!canEdit || entry == null) {
            return;
        }
        this.minecraft.setScreen(new ActionEditScreen(this, entry, canEdit));
    }

    private void toggle(Entry entry) {
        if (!canEdit || entry == null) {
            return;
        }
        ClientNet.send(new ActionAdminPayload("toggle", entry.id(), "", !entry.enabled()));
        this.status = (entry.enabled() ? "正在停用 " : "正在启用 ") + entry.id();
        this.rebuildWidgets();
    }

    private void ensureLoaded() {
        if (latest == null) {
            ClientNet.send(new ActionAdminPayload("list", "", "", false));
        }
    }

    // ---------------------------------------------------------------- 交互

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0 && mouseX >= barX - 2 && mouseX <= barX + 7
                && mouseY >= barTop && mouseY <= barTop + barHeight) {
            this.draggingBar = true;
            scrollToMouse(mouseY);
            return true;
        }
        if (button == 0 && mouseX >= contentX && mouseX <= contentX + contentWidth
                && mouseY >= listTop && mouseY <= listBottom) {
            int index = scroll + (int) ((mouseY - listTop) / ROW_H);
            if (index >= 0 && index < filtered.size()) {
                Entry entry = filtered.get(index);
                long now = System.currentTimeMillis();
                boolean again = entry.id().equals(lastClickId) && now - lastClickAt < 400L;
                boolean changed = !entry.id().equals(this.selectedId);
                this.selectedId = entry.id();
                this.lastClickId = entry.id();
                this.lastClickAt = now;
                if (again) {
                    openEditor(entry);
                } else if (changed) {
                    this.rebuildWidgets();
                }
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (draggingBar) {
            scrollToMouse(mouseY);
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        this.draggingBar = false;
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (mouseX >= contentX && mouseX <= contentX + contentWidth
                && mouseY >= listTop && mouseY <= listBottom) {
            this.scroll -= (int) Math.signum(scrollY) * 2;
            clampScroll();
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        // 搜索框有焦点时，方向键留给光标
        if (this.getFocused() instanceof EditBox) {
            return super.keyPressed(keyCode, scanCode, modifiers);
        }
        switch (keyCode) {
            case GLFW.GLFW_KEY_DOWN -> scroll += 1;
            case GLFW.GLFW_KEY_UP -> scroll -= 1;
            case GLFW.GLFW_KEY_PAGE_DOWN -> scroll += rows;
            case GLFW.GLFW_KEY_PAGE_UP -> scroll -= rows;
            case GLFW.GLFW_KEY_HOME -> scroll = 0;
            case GLFW.GLFW_KEY_END -> scroll = filtered.size();
            default -> {
                return super.keyPressed(keyCode, scanCode, modifiers);
            }
        }
        clampScroll();
        return true;
    }

    private void scrollToMouse(double mouseY) {
        int span = Math.max(1, filtered.size() - rows);
        double ratio = (mouseY - barTop) / Math.max(1.0, barHeight);
        this.scroll = (int) Math.round(Math.max(0, Math.min(1, ratio)) * span);
        clampScroll();
    }

    // ---------------------------------------------------------------- 渲染

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.ensureLoaded();
        super.render(graphics, mouseX, mouseY, partialTick);
        graphics.drawCenteredString(this.font, this.title, this.width / 2, 8, 0xFFEDF2FA);

        // 列表区域
        graphics.fill(contentX, listTop - 1, contentX + contentWidth, listBottom, 0x33000000);
        int hovered = hoveredRow(mouseX, mouseY);
        for (int i = 0; i < rows; i++) {
            int index = scroll + i;
            if (index >= filtered.size()) {
                break;
            }
            Entry entry = filtered.get(index);
            int y = listTop + i * ROW_H;
            boolean isSelected = entry.id().equals(selectedId);
            if (isSelected) {
                graphics.fill(contentX, y, contentX + contentWidth, y + ROW_H, 0x552F6FA8);
            } else if (i == hovered) {
                graphics.fill(contentX, y, contentX + contentWidth, y + ROW_H, 0x33FFFFFF);
            }
            int dot = entry.enabled() ? 0xFF7BD88F : 0xFF666666;
            graphics.fill(contentX + 4, y + 5, contentX + 8, y + 9, dot);

            int textColor = entry.enabled() ? 0xFFE6EDF5 : 0xFF7F8794;

            // 右侧：执行器（中文）+ 自定义标记，颜色表示善意/中性/恶意
            String tag = executorLabel(entry.executor());
            int tagW = this.font.width(tag);
            int tagX = contentX + contentWidth - tagW - 10;
            int titleRight = tagX - 6;
            if (entry.custom()) {
                String badge = "自定";
                int badgeW = this.font.width(badge);
                int badgeX = tagX - badgeW - 6;
                graphics.drawString(this.font, badge, badgeX, y + 4, 0xFFC792EA, false);
                titleRight = badgeX - 6;
            }
            String title = fit(entry.title(), titleRight - (contentX + 12));
            graphics.drawString(this.font, title, contentX + 12, y + 4, textColor, false);
            graphics.drawString(this.font, tag, tagX, y + 4, alignmentColor(entry), false);
        }

        if (filtered.isEmpty()) {
            graphics.drawString(this.font, all.isEmpty() ? "清单还没到…" : "没有匹配的指令",
                    contentX + 12, listTop + 8, 0xFFFFA0A0);
        }

        // 滚动条
        barX = contentX + contentWidth - 4;
        barTop = listTop;
        barHeight = Math.max(8, listBottom - listTop);
        boolean scrollable = filtered.size() > rows;
        if (scrollable) {
            graphics.fill(barX - 1, barTop, barX + 3, barTop + barHeight, 0x33FFFFFF);
            int thumbH = Math.max(10, (int) ((long) barHeight * rows / filtered.size()));
            int max = Math.max(1, filtered.size() - rows);
            int thumbY = barTop + (int) ((long) (barHeight - thumbH) * scroll / max);
            graphics.fill(barX - 1, thumbY, barX + 3, thumbY + thumbH, 0xFF6E8BB0);
        }

        String info = this.status.startsWith("共 ")
                ? "共 " + total + " 条 · 可用 " + enabledCount
                + " · 当前 " + filtered.size() + " 条"
                + (filtered.isEmpty() ? "" : "（" + (scroll + 1) + "–"
                + Math.min(filtered.size(), scroll + rows) + "）")
                : this.status;
        graphics.drawString(this.font, ClientAiStatus.trim(info, 80), contentX,
                listBottom + 2, 0xFF8FA0B5);

        Entry selected = selected();
        if (selected != null) {
            String line = selected.description().isBlank()
                    ? selected.id() + " · " + selected.executor() : selected.description();
            graphics.drawString(this.font, ClientAiStatus.trim(line, 60),
                    contentX + contentWidth - this.font.width(
                            ClientAiStatus.trim(line, 60)), listBottom + 2, 0xFF6E7787);
        }

        if (!canEdit) {
            graphics.drawString(this.font, "只读：可以浏览，改动需要管理员。",
                    contentX, this.height - 34, 0xFFFFA0A0);
        }
        if (scrollable && hoveredRow(mouseX, mouseY) < 0 && mouseY > listBottom) {
            graphics.drawString(this.font, "滚轮 / PgUp / PgDn 翻页", contentX,
                    listBottom + 2, 0xFF6E7787);
        }
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(graphics, mouseX, mouseY, partialTick);
        graphics.fill(this.contentX - 8, 4, this.contentX + this.contentWidth + 8,
                this.height - 4, 0xA00B0D12);
        graphics.fill(this.contentX - 8, 4, this.contentX + this.contentWidth + 8, 5, 0xFF3C4A5E);
    }

    /** 按像素裁剪标题，保证不会压到右侧标签。 */
    private String fit(String text, int maxWidth) {
        if (maxWidth <= 0) {
            return "";
        }
        if (this.font.width(text) <= maxWidth) {
            return text;
        }
        String trimmed = text;
        while (trimmed.length() > 1 && this.font.width(trimmed + "…") > maxWidth) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed + "…";
    }

    private static int alignmentColor(Entry entry) {
        if (entry.good()) {
            return 0xFF7BD88F;
        }
        if (entry.bad()) {
            return 0xFFE06C75;
        }
        return 0xFF9AA7B8;
    }

    /** 执行器中文名：英文枚举名对玩家没意义。 */
    static String executorLabel(String executor) {
        return switch (executor == null ? "" : executor.toUpperCase(Locale.ROOT)) {
            case "GIVE" -> "给予物品";
            case "EFFECT" -> "药水效果";
            case "DROP_EQUIPMENT" -> "卸装备";
            case "SCATTER_INVENTORY" -> "撒背包";
            case "SHUFFLE_INVENTORY" -> "打乱背包";
            case "TELEPORT" -> "传送";
            case "SUMMON" -> "召唤";
            case "XP" -> "经验";
            case "HEAL" -> "治疗";
            case "FEED" -> "饱食";
            case "REPAIR" -> "修装备";
            case "SOUND" -> "音效";
            case "ANNOUNCE" -> "公告";
            case "WEATHER" -> "天气";
            case "TIME" -> "时间";
            case "ATTRIBUTE" -> "属性";
            case "CONTROLS" -> "操控失控";
            case "VELOCITY" -> "击飞";
            case "FIREWORK" -> "烟花";
            case "KILL" -> "处死";
            case "TITLE" -> "屏幕标题";
            case "HURT" -> "伤害";
            case "TELEPORT_RANDOM" -> "随机传送";
            case "MOUNT" -> "坐骑";
            case "PARTICLE" -> "粒子";
            case "DROP_ITEMS" -> "掉落";
            case "SUMMON_PET" -> "宠物";
            case "TRANSFORM_ITEM" -> "物品变形";
            case "BOSSBAR" -> "BOSS 血条";
            case "RANDOM_EFFECT" -> "随机效果";
            default -> executor == null ? "" : executor.toLowerCase(Locale.ROOT);
        };
    }

    private int hoveredRow(double mouseX, double mouseY) {
        if (mouseX < contentX || mouseX > contentX + contentWidth
                || mouseY < listTop || mouseY >= listBottom) {
            return -1;
        }
        int index = (int) ((mouseY - listTop) / ROW_H);
        return index >= 0 && index < rows && scroll + index < filtered.size() ? index : -1;
    }

    @Override
    public void onClose() {
        this.minecraft.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private static String str(JsonObject o, String key) {
        return o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsString() : "";
    }

    private static boolean bool(JsonObject o, String key) {
        return o.has(key) && !o.get(key).isJsonNull() && o.get(key).getAsBoolean();
    }

    /** 清单中的一条。 */
    public record Entry(String id, String title, String description, String alignment,
                        String targetMode, String executor, boolean enabled, boolean custom,
                        String parameters) {

        boolean good() {
            return "good".equalsIgnoreCase(alignment);
        }

        boolean bad() {
            return "bad".equalsIgnoreCase(alignment);
        }
    }
}
