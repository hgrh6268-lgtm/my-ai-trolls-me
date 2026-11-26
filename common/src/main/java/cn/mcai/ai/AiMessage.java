package cn.mcai.ai;

import java.util.Locale;
import java.util.Objects;

/**
 * 一条 OpenAI 兼容的聊天消息。
 *
 * <p>纯数据对象，不依赖 Minecraft，便于脱离游戏环境测试。</p>
 */
public record AiMessage(String role, String content) {

    public static final String SYSTEM = "system";
    public static final String USER = "user";
    public static final String ASSISTANT = "assistant";
    public static final String TOOL = "tool";

    public AiMessage {
        role = normalizeRole(role);
        content = content == null ? "" : content;
    }

    public static AiMessage system(String content) {
        return new AiMessage(SYSTEM, content);
    }

    public static AiMessage user(String content) {
        return new AiMessage(USER, content);
    }

    public static AiMessage assistant(String content) {
        return new AiMessage(ASSISTANT, content);
    }

    public boolean isSystem() {
        return SYSTEM.equals(role);
    }

    public static String normalizeRole(String raw) {
        Objects.requireNonNull(raw, "role");
        String value = raw.trim().toLowerCase(Locale.ROOT);
        return switch (value) {
            case SYSTEM, USER, ASSISTANT, TOOL -> value;
            default -> throw new IllegalArgumentException("不支持的聊天角色: " + raw);
        };
    }
}
