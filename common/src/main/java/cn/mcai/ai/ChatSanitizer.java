package cn.mcai.ai;

/**
 * 聊天正文净化：本地小模型有时会模仿工具调用，把
 * {@code 【SILENT】 submit_decision({...})} 之类的内容直接写进正文。
 * 这里统一去掉标记、伪工具调用和残留 JSON，避免脏内容进入聊天栏。
 */
public final class ChatSanitizer {

    private static final String[] CUT_MARKERS = {
            "submit_decision", "\"choiceId\"", "\"targetAliases\"", "\"action\"", "\"mode\""
    };

    private ChatSanitizer() {
    }

    /** 清洗后为空即视为“不该发言”。 */
    public static boolean isSilent(String raw) {
        return clean(raw).isEmpty();
    }

    public static String clean(String raw) {
        if (raw == null) {
            return "";
        }
        String text = raw.replace('\r', '\n').replace('\u0000', ' ');

        // 去掉代码围栏
        text = text.replaceAll("(?m)^\\s*```[A-Za-z]*\\s*$", " ");

        // 去掉全角/半角包裹的系统标记：【SILENT】[AI]【界灵】等
        text = text.replaceAll(
                "(?i)[\\[【(（]\\s*(silent|silence|ai|界灵|system|系统|mcai)\\s*[\\]】)）]", " ");

        // 小模型常在台词末尾补一个 SILENT（“……。 SILENT”）：这不是台词，去掉
        text = text.replaceAll("(?i)(^|\\s)SILENCE?[\\s。.,，！!]*$", " ");

        // 从伪工具调用开始截断，后面全是模型臆造的 JSON
        int cut = -1;
        for (String marker : CUT_MARKERS) {
            int index = indexOfIgnoreCase(text, marker);
            if (index >= 0 && (cut < 0 || index < cut)) {
                cut = index;
            }
        }
        if (cut >= 0) {
            text = text.substring(0, cut);
        }

        // 去掉残留的内联 JSON 片段与孤立括号
        text = text.replaceAll("\\{[^{}]*}", " ");
        text = text.replaceAll("[\\[\\]{}<>]+", " ");
        text = text.replaceAll("(?m)^\\s*[}\\]].*$", " ");

        // 压缩空白
        text = text.replaceAll("[ \\t\\x0B\\f]+", " ");
        text = text.replaceAll("\\n{2,}", "\n").strip();

        // 只剩标点或引号时也视为空
        if (text.replaceAll("[\\p{Punct}\\s，。！？、；：“”‘’（）《》…—]", "").isEmpty()) {
            return "";
        }
        String bare = text.toLowerCase(java.util.Locale.ROOT).replaceAll("[\\s\"'“”‘’]", "");
        if (bare.equals("silent") || bare.equals("silence") || bare.equals("沉默")
                || bare.equals("不发言") || bare.equals("不理")) {
            return "";
        }
        return text;
    }

    private static int indexOfIgnoreCase(String text, String needle) {
        return text.toLowerCase(java.util.Locale.ROOT)
                .indexOf(needle.toLowerCase(java.util.Locale.ROOT));
    }
}
