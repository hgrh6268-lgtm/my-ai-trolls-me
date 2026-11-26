package cn.mcai.ai;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 一轮决策。字段与 {@code submit_decision} 工具的参数一一对应。
 *
 * @param mode          决策类型
 * @param choiceId      候选动作 ID；WAIT/ABANDON 时为 {@code null}
 * @param targetAliases 目标玩家（{@code P1} 等）；{@code ALL} 表示全部在线玩家
 * @param announcement  要发到游戏内的短句；可为 {@code null}
 * @param abandon       ABANDON 时的简短理由；可为 {@code null}
 * @param reason        给玩家看的选择理由或狠话，显示在抽卡结算面板；可为 {@code null}
 */
public record AiDecision(
        Mode mode,
        String choiceId,
        List<String> targetAliases,
        String announcement,
        String abandon,
        String reason,
        List<String> openDossiers
) {

    public static final String ALL = "ALL";
    public static final int MAX_TARGETS = 8;
    public static final int MAX_ANNOUNCEMENT_LENGTH = 280;
    public static final int MAX_ABANDON_LENGTH = 200;
    public static final int MAX_REASON_LENGTH = 240;

    public AiDecision {
        mode = mode == null ? Mode.WAIT : mode;
        choiceId = trimToNull(choiceId);
        announcement = clampText(trimToNull(announcement), MAX_ANNOUNCEMENT_LENGTH);
        abandon = clampText(trimToNull(abandon), MAX_ABANDON_LENGTH);
        reason = clampText(trimToNull(reason), MAX_REASON_LENGTH);
        targetAliases = normalizeTargets(targetAliases);
        openDossiers = openDossiers == null ? List.of()
                : openDossiers.stream().filter(Objects::nonNull)
                        .map(String::trim).filter(t -> !t.isEmpty())
                        .distinct().limit(8).toList();
        if (mode == Mode.WAIT || mode == Mode.ABANDON) {
            choiceId = null;
            targetAliases = List.of();
        }
    }

    /** 兼容旧的五/六字段调用。 */
    public AiDecision(Mode mode, String choiceId, List<String> targetAliases,
                      String announcement, String abandon) {
        this(mode, choiceId, targetAliases, announcement, abandon, null, List.of());
    }

    public AiDecision(Mode mode, String choiceId, List<String> targetAliases,
                      String announcement, String abandon, String reason) {
        this(mode, choiceId, targetAliases, announcement, abandon, reason, List.of());
    }

    public enum Mode {
        EXECUTE,
        PLEAD,
        WAIT,
        ABANDON;

        /** 宽容解析：未知值一律降级为 WAIT，避免模型胡写导致整轮失败。 */
        public static Mode parse(String raw) {
            if (raw == null) {
                return WAIT;
            }
            String value = raw.trim().toUpperCase(Locale.ROOT);
            return switch (value) {
                case "EXECUTE", "EXEC", "RUN", "ACTION" -> EXECUTE;
                case "PLEAD", "PLEA", "BEG", "REQUEST" -> PLEAD;
                case "ABANDON", "ABANDONED", "GIVE_UP", "QUIT" -> ABANDON;
                case "WAIT", "IDLE", "OBSERVE", "NONE", "" -> WAIT;
                default -> WAIT;
            };
        }
    }

    /** 宽容解析 JSON 对象；不做候选校验，建议随后调用 {@link #validated(Collection)}。 */
    public static AiDecision parse(JsonObject raw) {
        if (raw == null) {
            throw new AiException("决策 JSON 为空");
        }
        JsonObject json = unwrap(raw);
        boolean hasDecisionField = json.has("mode") || json.has("choiceId") || json.has("choice")
                || json.has("targetAliases") || json.has("targets") || json.has("announcement")
                || json.has("announce") || json.has("abandon");
        if (!hasDecisionField) {
            throw new AiException("JSON 不是决策对象");
        }

        JsonElement modeElement = json.get("mode");
        String modeText = modeElement != null && modeElement.isJsonPrimitive()
                ? modeElement.getAsString() : null;

        JsonElement abandonElement = json.get("abandon");
        boolean abandonFlag = abandonElement != null && abandonElement.isJsonPrimitive()
                && abandonElement.getAsJsonPrimitive().isBoolean()
                && abandonElement.getAsBoolean();
        String abandonText;
        if (abandonElement != null && abandonElement.isJsonPrimitive()
                && abandonElement.getAsJsonPrimitive().isBoolean()) {
            abandonText = optString(json, "abandonReason");
            if (abandonText == null) {
                abandonText = optString(json, "reason");
            }
        } else {
            abandonText = optString(json, "abandon");
            if (abandonText == null) {
                abandonText = optString(json, "abandonReason");
            }
        }

        String choiceId = optString(json, "choiceId");
        if (choiceId == null) {
            choiceId = optString(json, "choice");
        }

        Mode mode;
        if (modeText == null || modeText.isBlank()) {
            if (abandonFlag) {
                mode = Mode.ABANDON;
            } else if (choiceId != null && !choiceId.isBlank()) {
                mode = Mode.EXECUTE;
            } else {
                mode = Mode.WAIT;
            }
        } else {
            mode = Mode.parse(modeText);
            if (abandonFlag) {
                mode = Mode.ABANDON;
            }
        }

        List<String> targets = parseTargets(json.has("targetAliases")
                ? json.get("targetAliases") : json.get("targets"));

        String announcement = optString(json, "announcement");
        if (announcement == null) {
            announcement = optString(json, "announce");
        }

        String reason = optString(json, "reason");
        if (reason == null) {
            reason = optString(json, "why");
        }

        List<String> dossiers = parseStrings(json.get("openDossiers"));
        return new AiDecision(mode, choiceId, targets, announcement, abandonText, reason, dossiers);
    }

    private static JsonObject unwrap(JsonObject raw) {
        if (raw.has("decision") && raw.get("decision").isJsonObject()) {
            return raw.getAsJsonObject("decision");
        }
        if (raw.has("submit_decision") && raw.get("submit_decision").isJsonObject()) {
            return raw.getAsJsonObject("submit_decision");
        }
        JsonElement arguments = raw.get("arguments");
        if (arguments != null) {
            if (arguments.isJsonObject()) {
                return arguments.getAsJsonObject();
            }
            // 容忍模型把 arguments 再序列化成字符串
            if (arguments.isJsonPrimitive() && arguments.getAsJsonPrimitive().isString()) {
                try {
                    return AiJson.extractFirstJsonObject(arguments.getAsString());
                } catch (AiException ignored) {
                    // 落回原对象，走“不是决策对象”的明确失败
                }
            }
        }
        return raw;
    }

    /** 卷宗编号是 d 开头的普通字符串，不能走玩家代号的规范化。 */
    private static List<String> parseStrings(JsonElement element) {
        if (element == null || element.isJsonNull()) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        if (element.isJsonArray()) {
            for (JsonElement e : element.getAsJsonArray()) {
                if (e != null && e.isJsonPrimitive()) {
                    out.add(e.getAsString());
                }
            }
        } else if (element.isJsonPrimitive()) {
            out.add(element.getAsString());
        }
        return out;
    }

    private static List<String> parseTargets(JsonElement element) {
        if (element == null || element.isJsonNull()) {
            return List.of();
        }
        List<String> raw = new ArrayList<>();
        if (element.isJsonArray()) {
            for (JsonElement e : element.getAsJsonArray()) {
                if (e != null && e.isJsonPrimitive()) {
                    raw.add(e.getAsString());
                }
            }
        } else if (element.isJsonPrimitive()) {
            raw.add(element.getAsString());
        }
        return normalizeTargets(raw);
    }

    /** 规范化目标列表：去空白、转大写、过滤非法编号、去重；出现 ALL 时只保留 ALL。 */
    public static List<String> normalizeTargets(Collection<String> raw) {
        if (raw == null || raw.isEmpty()) {
            return List.of();
        }
        Set<String> collected = new LinkedHashSet<>();
        boolean all = false;
        for (String value : raw) {
            if (value == null) {
                continue;
            }
            for (String part : value.split("[,，;；\\s]+")) {
                String alias = part.trim().toUpperCase(Locale.ROOT);
                if (alias.isEmpty()) {
                    continue;
                }
                if (ALL.equals(alias)) {
                    all = true;
                } else if (PlayerRef.isAlias(alias)) {
                    collected.add(alias);
                }
            }
        }
        if (all) {
            return List.of(ALL);
        }
        return collected.stream().limit(MAX_TARGETS).toList();
    }

    /**
     * 校验并归一化：choiceId 必须属于候选集合，EXECUTE 必须给出 choiceId。
     *
     * @throws AiException 当引用候选之外的动作或缺少必要字段时
     */
    public AiDecision validated(Collection<String> candidateIds) {
        Set<String> allowed = candidateIds == null ? Set.of() : candidateIds.stream()
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toUnmodifiableSet());

        String id = choiceId;
        if (id != null && !allowed.contains(id)) {
            throw new AiException("决策引用了候选之外的 choiceId: " + id);
        }
        if (mode == Mode.EXECUTE && id == null) {
            throw new AiException("EXECUTE 决策缺少 choiceId");
        }
        if (mode == Mode.WAIT || mode == Mode.ABANDON) {
            return new AiDecision(mode, null, List.of(), announcement, abandon, reason, openDossiers);
        }
        return new AiDecision(mode, id, targetAliases, announcement, abandon, reason, openDossiers);
    }

    public static AiDecision waitFor(String announcement) {
        return new AiDecision(Mode.WAIT, null, List.of(), announcement, null, null);
    }

    public boolean isAbandon() {
        return mode == Mode.ABANDON;
    }

    public boolean targetsAll() {
        return targetAliases.contains(ALL);
    }

    public String announcementOr(String fallback) {
        return announcement == null || announcement.isBlank() ? fallback : announcement;
    }

    public String abandonReason() {
        return abandon;
    }

    /** 结算面板用的理由：优先 reason，其次 announcement，最后用兜底文案。 */
    public String reasonOr(String fallback) {
        if (reason != null && !reason.isBlank()) {
            return reason;
        }
        if (announcement != null && !announcement.isBlank()) {
            return announcement;
        }
        return fallback;
    }

    /** 序列化为工具参数形状，便于日志与离线测试（不含任何隐私内容之外的信息）。 */
    public JsonObject toJson() {
        JsonObject o = new JsonObject();
        o.addProperty("mode", mode.name());
        o.add("choiceId", choiceId == null ? null : new JsonPrimitive(choiceId));
        JsonArray targets = new JsonArray();
        targetAliases.forEach(targets::add);
        o.add("targetAliases", targets);
        o.add("announcement", announcement == null ? null : new JsonPrimitive(announcement));
        o.add("abandon", abandon == null ? null : new JsonPrimitive(abandon));
        o.add("reason", reason == null ? null : new JsonPrimitive(reason));
        return o;
    }

    private static String optString(JsonObject o, String key) {
        JsonElement e = o.get(key);
        if (e == null || e.isJsonNull() || !e.isJsonPrimitive()) {
            return null;
        }
        return e.getAsString();
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String clampText(String value, int max) {
        if (value == null || value.length() <= max) {
            return value;
        }
        return value.substring(0, max);
    }
}
