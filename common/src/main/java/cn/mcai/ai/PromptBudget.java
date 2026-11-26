package cn.mcai.ai;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * 粗略的上下文预算工具。本地模型只有 8K 上下文，而聊天、事件、求情记录都可能
 * 被长句撑大，所以每次组装提示词前都按 token 估算裁剪：
 * <ul>
 *   <li>{@link #head} 用于人设，保留开头，末尾加省略标记；</li>
 *   <li>{@link #tail} 用于事件与聊天，保留最近的内容，丢掉更早的部分。</li>
 * </ul>
 *
 * <p>估算规则偏保守：CJK 字符按 1 token，其它字符按 0.34 token。</p>
 */
public final class PromptBudget {

    private PromptBudget() {
    }

    public static int estimateTokens(String text) {
        if (text == null || text.isEmpty()) {
            return 0;
        }
        int cjk = 0;
        int other = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\n' || c == '\r') {
                continue;
            }
            if (c >= 0x2E80) {
                cjk++;
            } else {
                other++;
            }
        }
        return cjk + (int) Math.ceil(other * 0.34);
    }

    /** 保留开头，超出预算时截断并标注。 */
    public static String head(String text, int maxTokens) {
        if (text == null || text.isBlank()) {
            return "";
        }
        if (estimateTokens(text) <= maxTokens) {
            return text;
        }
        int limit = Math.max(32, maxTokens);
        String cut = text.length() <= limit ? text : text.substring(0, limit);
        return cut.stripTrailing() + "\n（内容过长，后面部分已省略）";
    }

    /** 保留最后的若干行，超出预算时丢掉更早的内容。 */
    public static String tail(String text, int maxTokens) {
        if (text == null || text.isBlank()) {
            return "";
        }
        if (estimateTokens(text) <= maxTokens) {
            return text;
        }
        String[] lines = text.split("\n");
        Deque<String> kept = new ArrayDeque<>();
        int used = 0;
        for (int i = lines.length - 1; i >= 0; i--) {
            int cost = estimateTokens(lines[i]) + 1;
            if (!kept.isEmpty() && used + cost > maxTokens) {
                break;
            }
            kept.addFirst(lines[i]);
            used += cost;
            if (used >= maxTokens) {
                break;
            }
        }
        return "（更早的内容已省略）\n" + String.join("\n", kept);
    }
}
