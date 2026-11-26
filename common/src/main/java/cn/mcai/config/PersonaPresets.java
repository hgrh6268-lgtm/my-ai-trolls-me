package cn.mcai.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 人物设定预设：两个官方预设（写在代码里、不可删除）+ 玩家自己存的预设。
 *
 * <p>自定义部分存在 {@code config/mcai-personas.json}，格式
 * {@code {"custom":[{"name":"…","prompt":"…"}]}}。预设正文里的 {@code {name}}
 * 会在套用时替换成当前 AI 名字，这样改名后预设也不会突然自称“界灵”。</p>
 */
public final class PersonaPresets {
    private static final Logger LOGGER = LoggerFactory.getLogger("mcai-persona");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final int MAX_CUSTOM = 30;
    public static final int MAX_NAME = 24;

    /** 一条预设。{@code builtin} 为真时只读。 */
    public record Preset(String name, String prompt, boolean builtin) {
    }

    private final Path file;
    private final List<Preset> custom = new ArrayList<>();

    public PersonaPresets(Path file) {
        this.file = file;
        load();
    }

    /** 两个官方预设。 */
    public static List<Preset> builtins() {
        return List.of(
                new Preset("官方 · 毒舌观察者", McAiConfig.DEFAULT_PROMPT.strip(), true),
                new Preset("官方 · 温和旁白", """
                        你是「{name}」，一个安静待在 Minecraft 世界里的旁观者。
                        语气温和、句子短：先说看到的事实，再给一句能用得上的提醒。
                        不嘲讽、不吓人、不炫耀能力，也不主动提自己能做什么。
                        玩家受伤或迷路时先关心，再建议；没事的时候可以安静不说话。
                        你只能观察、说话，以及在候选动作里挑一个执行；候选之外的事一律不做。
                        """.strip(), true));
    }

    public List<Preset> all() {
        List<Preset> list = new ArrayList<>(builtins());
        list.addAll(custom);
        return list;
    }

    public List<Preset> customOnly() {
        return List.copyOf(custom);
    }

    public Preset find(String name) {
        if (name == null || name.isBlank()) {
            return null;
        }
        String key = name.strip();
        for (Preset preset : all()) {
            if (preset.name().equalsIgnoreCase(key)) {
                return preset;
            }
        }
        return null;
    }

    /** 新建或覆盖一个自定义预设；名字与官方预设重名会被拒绝。 */
    public Preset save(String rawName, String prompt) {
        String name = sanitize(rawName);
        if (name.isBlank()) {
            throw new IllegalArgumentException("预设名不能为空");
        }
        for (Preset builtin : builtins()) {
            if (builtin.name().equalsIgnoreCase(name)) {
                throw new IllegalArgumentException("这个名字和官方预设重了，换一个");
            }
        }
        String body = prompt == null ? "" : prompt.strip();
        if (body.isBlank()) {
            throw new IllegalArgumentException("当前人物设定是空的，没什么可存");
        }
        Preset preset = new Preset(name, body, false);
        boolean replaced = false;
        for (int i = 0; i < custom.size(); i++) {
            if (custom.get(i).name().equalsIgnoreCase(name)) {
                custom.set(i, preset);
                replaced = true;
                break;
            }
        }
        if (!replaced) {
            if (custom.size() >= MAX_CUSTOM) {
                throw new IllegalArgumentException("自定义预设最多 " + MAX_CUSTOM + " 个，先删一个");
            }
            custom.add(preset);
        }
        save();
        return preset;
    }

    public void delete(String rawName) {
        String name = sanitize(rawName);
        for (Preset builtin : builtins()) {
            if (builtin.name().equalsIgnoreCase(name)) {
                throw new IllegalArgumentException("官方预设不能删除");
            }
        }
        if (custom.removeIf(preset -> preset.name().equalsIgnoreCase(name))) {
            save();
        }
    }

    /** 预设正文里的 {name} 换成当前名字。 */
    public static String applyName(String prompt, String aiName) {
        String name = aiName == null || aiName.isBlank() ? McAiConfig.DEFAULT_NAME : aiName.strip();
        return prompt == null ? "" : prompt.replace("{name}", name);
    }

    private static String sanitize(String raw) {
        if (raw == null) {
            return "";
        }
        String name = raw.replaceAll("[\\p{Cntrl}【】\\[\\]]", "").strip();
        return name.length() <= MAX_NAME ? name : name.substring(0, MAX_NAME);
    }

    private void load() {
        if (file == null || !Files.isRegularFile(file)) {
            return;
        }
        try {
            String text = Files.readString(file, StandardCharsets.UTF_8);
            JsonElement root = JsonParser.parseString(text);
            if (!root.isJsonObject()) {
                return;
            }
            JsonArray array = root.getAsJsonObject().getAsJsonArray("custom");
            if (array == null) {
                return;
            }
            Map<String, Preset> unique = new LinkedHashMap<>();
            for (JsonElement element : array) {
                if (!element.isJsonObject()) {
                    continue;
                }
                JsonObject o = element.getAsJsonObject();
                String name = sanitize(getString(o, "name"));
                String prompt = getString(o, "prompt");
                if (name.isBlank() || prompt.isBlank()) {
                    continue;
                }
                unique.put(name.toLowerCase(Locale.ROOT), new Preset(name, prompt, false));
            }
            custom.clear();
            custom.addAll(unique.values());
            LOGGER.info("已载入 {} 个自定义人物预设", custom.size());
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("读取人物预设失败，忽略：{}", e.getClass().getSimpleName());
        }
    }

    private void save() {
        if (file == null) {
            return;
        }
        JsonObject root = new JsonObject();
        JsonArray array = new JsonArray();
        for (Preset preset : custom) {
            JsonObject o = new JsonObject();
            o.addProperty("name", preset.name());
            o.addProperty("prompt", preset.prompt());
            array.add(o);
        }
        root.add("custom", array);
        try {
            Path dir = file.toAbsolutePath().getParent();
            if (dir != null) {
                Files.createDirectories(dir);
            }
            Files.writeString(file, GSON.toJson(root) + System.lineSeparator(),
                    StandardCharsets.UTF_8);
        } catch (IOException e) {
            LOGGER.warn("保存人物预设失败：{}", e.getClass().getSimpleName());
        }
    }

    private static String getString(JsonObject o, String key) {
        return o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsString() : "";
    }
}
