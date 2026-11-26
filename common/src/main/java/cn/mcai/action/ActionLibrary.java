package cn.mcai.action;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 动作库：内置 250 条 + 玩家自定义指令（存于 config/mcai-actions.json）。
 *
 * <p>自定义文件形如 {@code {"custom":[动作...],"disabled":["内置id", ...]}}：
 * 自定义动作可随时增删改，内置动作只能启停（不覆盖原始资源）。</p>
 *
 * <p>任何改动都会先跑 {@link ActionParameterValidator}；不合法的条目只记日志、不加载，
 * 不会让服务端起不来。</p>
 */
public final class ActionLibrary {
    public static final String RESOURCE_PATH = "/data/mcai/actions.json";
    /** 内置动作数量；只用于日志与文档，不再强制“必须正好这么多”。 */
    public static final int BUNDLED_ACTION_COUNT = 250;
    /** 每轮默认摊开的候选数量。 */
    public static final int DRAW_COUNT = 5;
    public static final int MAX_CUSTOM_ACTIONS = 200;
    private static final Pattern CUSTOM_ID = Pattern.compile("[a-z0-9_]{2,40}");

    private static final Logger LOGGER = LoggerFactory.getLogger("mcai/actions");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private final Path storePath;
    private final Map<String, ActionDefinition> bundled = new LinkedHashMap<>();
    private final Map<String, ActionDefinition> custom = new LinkedHashMap<>();
    private final Set<String> disabled = new LinkedHashSet<>();
    private volatile List<ActionDefinition> effective = List.of();

    /** 只读内置动作（测试/无持久化场景）。 */
    public ActionLibrary() {
        this(null, loadBundledActions());
    }

    /** 带自定义动作文件；文件不存在时只加载内置。 */
    public ActionLibrary(Path storePath) {
        this(storePath, loadBundledActions());
    }

    /** 测试用：直接给一批内置动作，不做数量硬校验（只要求能抽满一手牌）。 */
    public ActionLibrary(Collection<ActionDefinition> actions) {
        this(null, actions);
    }

    private ActionLibrary(Path storePath, Collection<ActionDefinition> bundledActions) {
        this.storePath = storePath;
        if (bundledActions == null || bundledActions.isEmpty()) {
            throw new IllegalStateException("动作库为空");
        }
        for (ActionDefinition action : bundledActions) {
            if (action == null || action.id() == null || action.id().isBlank()) {
                throw new IllegalStateException("Every action must have a non-blank id");
            }
            if (action.title() == null || action.description() == null
                    || action.alignment() == null || action.targetMode() == null
                    || action.executor() == null) {
                throw new IllegalStateException("Action " + action.id()
                        + " is missing a required field or has an unknown enum value");
            }
            if (bundled.putIfAbsent(action.id(), action) != null) {
                throw new IllegalStateException("Duplicate action id: " + action.id());
            }
            ActionParameterValidator.validate(action);
        }
        loadCustom();
        rebuild();
    }

    /** 把面板/命令提交的一行 JSON 解析成动作；缺 enabled 时默认启用。 */
    public static ActionDefinition parseDefinition(String json) {
        if (json == null || json.isBlank()) {
            throw new IllegalArgumentException("指令 JSON 为空");
        }
        try {
            JsonObject o = JsonParser.parseString(json).getAsJsonObject();
            if (!o.has("enabled")) {
                o.addProperty("enabled", true);
            }
            ActionDefinition action = GSON.fromJson(o, ActionDefinition.class);
            if (action == null) {
                throw new IllegalArgumentException("指令 JSON 解析为空");
            }
            return action;
        } catch (JsonParseException e) {
            throw new IllegalArgumentException("指令 JSON 格式错误：" + e.getMessage(), e);
        }
    }

    public static ActionLibrary fromJson(Reader reader) {
        try {
            ActionsFile file = GSON.fromJson(reader, ActionsFile.class);
            if (file == null) {
                throw new IllegalStateException("actions.json is empty");
            }
            return new ActionLibrary(file.actions());
        } catch (JsonParseException exception) {
            throw new IllegalStateException("Invalid actions.json", exception);
        }
    }

    public ActionDefinition get(String id) {
        return id == null ? null : find(id);
    }

    public List<ActionDefinition> all() {
        return effective;
    }

    /** 所有条目（含被停用的），给指令库面板列清单用。 */
    public List<ActionDefinition> everything() {
        List<ActionDefinition> out = new ArrayList<>(bundled.size() + custom.size());
        for (ActionDefinition action : bundled.values()) {
            out.add(action.enabled() && !disabled.contains(action.id())
                    ? action : withEnabled(action, false));
        }
        out.addAll(custom.values());
        return List.copyOf(out);
    }

    public boolean isCustom(String id) {
        return id != null && custom.containsKey(id);
    }

    public Path storePath() {
        return storePath;
    }

    /**
     * 洗牌后取前 {@code count} 张。不看权重、冷却、倾向或上一轮结果。
     */
    public List<ActionDefinition> drawCards(int count) {
        return drawCards(effective, count);
    }

    public List<ActionDefinition> drawCards() {
        return drawCards(effective, DRAW_COUNT);
    }

    public static List<ActionDefinition> drawCards(Collection<ActionDefinition> actions) {
        return drawCards(actions, DRAW_COUNT);
    }

    public static List<ActionDefinition> drawCards(Collection<ActionDefinition> actions, int count) {
        if (actions == null) {
            throw new IllegalArgumentException("actions must not be null");
        }
        int wanted = Math.max(1, count);
        List<ActionDefinition> shuffled = new ArrayList<>();
        for (ActionDefinition action : actions) {
            if (action != null && action.enabled()) {
                shuffled.add(action);
            }
        }
        Collections.shuffle(shuffled);
        if (shuffled.size() < wanted) {
            throw new IllegalStateException("At least " + wanted + " enabled actions are required");
        }
        return List.copyOf(shuffled.subList(0, wanted));
    }

    // ------------------------------------------------------------------ 编辑

    /** 新增或修改一条自定义动作；内置 id 不允许覆盖。 */
    public synchronized void upsertCustom(ActionDefinition action) {
        validateCustom(action, action.id());
        if (bundled.containsKey(action.id())) {
            throw new IllegalArgumentException("不能覆盖内置指令：" + action.id());
        }
        if (!custom.containsKey(action.id()) && custom.size() >= MAX_CUSTOM_ACTIONS) {
            throw new IllegalArgumentException("自定义指令最多 " + MAX_CUSTOM_ACTIONS + " 条");
        }
        custom.put(action.id(), action);
        disabled.remove(action.id());
        save();
        rebuild();
    }

    /** 只删自定义指令；内置的只能停用。 */
    public synchronized void deleteCustom(String id) {
        if (!custom.containsKey(id)) {
            throw new IllegalArgumentException("只能删除自定义指令：" + id);
        }
        custom.remove(id);
        disabled.remove(id);
        save();
        rebuild();
    }

    /** 启停任意指令（内置的通过 disabled 列表记录）。 */
    public synchronized void setEnabled(String id, boolean enabled) {
        if (custom.containsKey(id)) {
            ActionDefinition action = custom.get(id);
            custom.put(id, withEnabled(action, enabled));
        } else if (bundled.containsKey(id)) {
            if (enabled) {
                disabled.remove(id);
            } else {
                disabled.add(id);
            }
        } else {
            throw new IllegalArgumentException("没有这条指令：" + id);
        }
        save();
        rebuild();
    }

    /** 重新读内置资源与自定义文件。 */
    public synchronized void reload() {
        bundled.clear();
        for (ActionDefinition action : loadBundledActions()) {
            bundled.put(action.id(), action);
        }
        loadCustom();
        rebuild();
        LOGGER.info("动作库已重载：内置 {} 条，自定义 {} 条，停用 {} 条",
                bundled.size(), custom.size(), disabled.size());
    }

    // ------------------------------------------------------------------ 内部

    private ActionDefinition find(String id) {
        ActionDefinition action = custom.get(id);
        if (action != null) {
            return action;
        }
        ActionDefinition base = bundled.get(id);
        if (base == null) {
            return null;
        }
        return disabled.contains(id) ? withEnabled(base, false) : base;
    }

    private void rebuild() {
        List<ActionDefinition> out = new ArrayList<>(bundled.size() + custom.size());
        for (ActionDefinition action : bundled.values()) {
            if (!disabled.contains(action.id()) && action.enabled()) {
                out.add(action);
            }
        }
        for (ActionDefinition action : custom.values()) {
            if (action.enabled()) {
                out.add(action);
            }
        }
        effective = List.copyOf(out);
    }

    private void validateCustom(ActionDefinition action, String id) {
        if (action == null) {
            throw new IllegalArgumentException("指令内容为空");
        }
        if (id == null || !CUSTOM_ID.matcher(id).matches()) {
            throw new IllegalArgumentException(
                    "id 只能用小写字母、数字、下划线，长度 2–40：" + id);
        }
        if (action.title() == null || action.title().isBlank()
                || action.title().length() > 40) {
            throw new IllegalArgumentException("标题不能为空且不超过 40 字");
        }
        if (action.description() == null || action.description().isBlank()
                || action.description().length() > 200) {
            throw new IllegalArgumentException("描述不能为空且不超过 200 字");
        }
        if (action.alignment() == null || action.targetMode() == null
                || action.executor() == null) {
            throw new IllegalArgumentException("倾向、目标模式、执行器都必须填写");
        }
        ActionParameterValidator.validate(action);
    }

    private void loadCustom() {
        custom.clear();
        disabled.clear();
        if (storePath == null || !Files.exists(storePath)) {
            return;
        }
        try {
            String text = Files.readString(storePath, StandardCharsets.UTF_8);
            CustomFile file = GSON.fromJson(text, CustomFile.class);
            if (file == null) {
                return;
            }
            if (file.disabled() != null) {
                for (String id : file.disabled()) {
                    if (id != null && bundled.containsKey(id.strip())) {
                        disabled.add(id.strip());
                    }
                }
            }
            if (file.custom() != null) {
                for (ActionDefinition action : file.custom()) {
                    if (action == null) {
                        continue;
                    }
                    try {
                        validateCustom(action, action.id());
                        if (bundled.containsKey(action.id())) {
                            throw new IllegalArgumentException("与内置 id 冲突");
                        }
                        if (custom.size() >= MAX_CUSTOM_ACTIONS) {
                            break;
                        }
                        custom.put(action.id(), action);
                    } catch (RuntimeException e) {
                        LOGGER.warn("跳过非法自定义指令 {}：{}", action.id(), e.getMessage());
                    }
                }
            }
            LOGGER.info("已加载自定义指令 {} 条，停用内置 {} 条", custom.size(), disabled.size());
        } catch (IOException | JsonParseException e) {
            LOGGER.warn("读取自定义指令失败（{}），本次只用内置", e.getMessage());
        }
    }

    private void save() {
        if (storePath == null) {
            return;
        }
        try {
            Path parent = storePath.toAbsolutePath().getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            JsonObject root = new JsonObject();
            root.add("custom", GSON.toJsonTree(new ArrayList<>(custom.values())));
            root.add("disabled", GSON.toJsonTree(new ArrayList<>(disabled)));
            Files.writeString(storePath, GSON.toJson(root), StandardCharsets.UTF_8);
        } catch (IOException e) {
            LOGGER.warn("保存自定义指令失败：{}", e.getMessage());
        }
    }

    private static ActionDefinition withEnabled(ActionDefinition action, boolean enabled) {
        return new ActionDefinition(action.id(), action.title(), action.description(),
                action.alignment(), action.targetMode(), action.executor(), action.parameters(),
                enabled);
    }

    private static List<ActionDefinition> loadBundledActions() {
        try (InputStream stream = ActionLibrary.class.getResourceAsStream(RESOURCE_PATH)) {
            if (stream == null) {
                throw new IllegalStateException("Missing bundled resource " + RESOURCE_PATH);
            }
            try (Reader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                ActionsFile file = GSON.fromJson(reader, ActionsFile.class);
                if (file == null || file.actions() == null) {
                    throw new IllegalStateException("actions.json is empty");
                }
                return file.actions();
            }
        } catch (IOException exception) {
            throw new IllegalStateException("Could not read " + RESOURCE_PATH, exception);
        }
    }

    private record ActionsFile(List<ActionDefinition> actions) {
    }

    private record CustomFile(List<ActionDefinition> custom, List<String> disabled) {
    }
}
