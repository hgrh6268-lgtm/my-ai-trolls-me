package cn.mcai.ai;

/**
 * 从“正在一点点变长的 JSON”里实时抠出某个字符串字段的值。
 *
 * <p>裁决台词藏在工具调用参数里：{@code {"mode":"PLEAD","announcement":"牌我看好了…"}}。
 * 流式时这段 JSON 是被切碎一段一段送来的，可能切在 {@code "announce}、
 * 反斜杠转义、或半个 Unicode 转义的任意位置。这个类的职责就是把每次新增的碎片吃进去，
 * 吐出“到此刻为止已经能看的整句”，切在哪都不许崩、不许吞字。</p>
 *
 * <p>只处理 {@code "字段名": "…"} 这种顶层/任意层级的字符串值；找到第一个就停下，
 * 后面的同名字段（理论上没有）不管。</p>
 */
public final class JsonFieldTap {

    private final String quotedKey;
    private final StringBuilder out = new StringBuilder();

    /** 还没找到 key 时，下次从哪里开始找（回退一点，避免 key 被切在两段之间）。 */
    private int searchFrom;
    private boolean inValue;
    /** 下一个要解码的字符下标。 */
    private int pos;
    private boolean escaped;
    /** {@code \\uXXXX} 已经开始读了几位十六进制。 */
    private int unicodeDigits;
    private int unicodeValue;
    /** 高位代理暂存：单个代理字符不能先发出去，要等配对。 */
    private char pendingHigh;
    private boolean finished;

    public JsonFieldTap(String field) {
        if (field == null || field.isBlank()) {
            throw new IllegalArgumentException("field 不能为空");
        }
        this.quotedKey = "\"" + field.strip() + "\"";
    }

    /**
     * 喂进“到目前为止累积的全部参数文本”（不是增量），返回截至此刻解码出的整句。
     *
     * @param accumulated 累积的 JSON 文本；只允许在后面追加，不允许改写前面
     */
    public String update(String accumulated) {
        if (accumulated == null) {
            return out.toString();
        }
        if (!finished && !inValue) {
            locateValue(accumulated);
        }
        if (!finished && inValue) {
            decode(accumulated);
        }
        return out.toString();
    }

    /** 已经抠出来的整句（结束后就是最终值）。 */
    public String value() {
        return out.toString();
    }

    /** 已经读到了收尾的引号。 */
    public boolean finished() {
        return finished;
    }

    private void locateValue(String text) {
        int keyAt = text.indexOf(quotedKey, Math.min(searchFrom, text.length()));
        if (keyAt < 0) {
            // key 可能正被切在两段之间：留一点重叠，下一轮重新找
            searchFrom = Math.max(0, text.length() - quotedKey.length() + 1);
            return;
        }
        int i = keyAt + quotedKey.length();
        i = skipSpace(text, i);
        if (i >= text.length()) {
            return; // 冒号还没来
        }
        if (text.charAt(i) != ':') {
            // 不是"值"，可能是描述文字里的同名字符串：跳过继续找
            searchFrom = keyAt + quotedKey.length();
            return;
        }
        i = skipSpace(text, i + 1);
        if (i >= text.length()) {
            searchFrom = keyAt; // 值还没开始，下一轮从 key 重找
            return;
        }
        if (text.charAt(i) != '"') {
            // 不是字符串值（理论上 announcement 一定是），放弃
            searchFrom = i;
            return;
        }
        inValue = true;
        pos = i + 1;
    }

    private void decode(String text) {
        while (pos < text.length()) {
            char c = text.charAt(pos);
            if (unicodeDigits > 0) {
                int digit = Character.digit(c, 16);
                if (digit < 0) {
                    // 坏掉的 unicode 转义：原样留着，别把后面全吞了
                    unicodeDigits = 0;
                    emit((char) unicodeValue);
                    continue;
                }
                unicodeValue = unicodeValue * 16 + digit;
                unicodeDigits--;
                pos++;
                if (unicodeDigits == 0) {
                    emit((char) unicodeValue);
                }
                continue;
            }
            if (escaped) {
                escaped = false;
                pos++;
                switch (c) {
                    case 'n' -> emit('\n');
                    case 't' -> emit('\t');
                    case 'r' -> emit('\r');
                    case 'b' -> emit('\b');
                    case 'f' -> emit('\f');
                    case 'u' -> {
                        unicodeDigits = 4;
                        unicodeValue = 0;
                    }
                    default -> emit(c);
                }
                continue;
            }
            if (c == '\\') {
                escaped = true;
                pos++;
                continue;
            }
            if (c == '"') {
                finish();
                return;
            }
            pos++;
            emit(c);
        }
    }

    private void emit(char c) {
        if (pendingHigh != 0) {
            char high = pendingHigh;
            pendingHigh = 0;
            out.append(high);
        }
        if (Character.isHighSurrogate(c)) {
            pendingHigh = c;
            return;
        }
        out.append(c);
    }

    private void finish() {
        if (pendingHigh != 0) {
            out.append(pendingHigh);
            pendingHigh = 0;
        }
        inValue = false;
        finished = true;
    }

    private static int skipSpace(String text, int from) {
        int i = from;
        while (i < text.length() && Character.isWhitespace(text.charAt(i))) {
            i++;
        }
        return i;
    }
}
