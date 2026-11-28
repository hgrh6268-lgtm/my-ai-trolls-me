package cn.mcai.ai;

/**
 * 台词“铺开”的节奏计算：给定文本与目标时长，算出某一刻应该露出几个字。
 *
 * <p>抽出来是为了能无头测：这玩意儿算错，玩家就会看到字幕提前跑完（然后干等声音）
 * 或者迟迟不出现。</p>
 */
public final class SpeechTiming {

    public static final int MIN_CPS = 4;
    public static final int MAX_CPS = 40;
    /** 中文正常语速大约每秒 4–6 个字；12 字/秒是“说话偏快”的观感，做默认值。 */
    public static final int DEFAULT_CPS = 12;
    /** 再短的一句也留一点展示时间，免得一闪而过。 */
    public static final int MIN_DURATION_MS = 600;

    private SpeechTiming() {
    }

    public static int clampCps(int cps) {
        return Math.max(MIN_CPS, Math.min(MAX_CPS, cps));
    }

    /** 按字速算这句要铺多久；{@code text} 按字符数算（中文一字一音，够用）。 */
    public static int durationMs(String text, int cps) {
        int chars = text == null ? 0 : text.length();
        if (chars <= 0) {
            return 0;
        }
        int speed = clampCps(cps);
        return Math.max(MIN_DURATION_MS, (int) Math.ceil(chars * 1000.0 / speed));
    }

    /**
     * 到 {@code elapsedMs} 为止应该露出几个字。
     *
     * @param totalChars 这句一共多少字
     * @param elapsedMs  已经过去多久
     * @param durationMs 整句计划铺多久（来自音频时长或字速计算）
     * @return 0..totalChars
     */
    public static int visibleChars(int totalChars, long elapsedMs, int durationMs) {
        if (totalChars <= 0) {
            return 0;
        }
        if (durationMs <= 0 || elapsedMs >= durationMs) {
            return totalChars;
        }
        if (elapsedMs <= 0) {
            return 0;
        }
        long shown = totalChars * elapsedMs / durationMs;
        return (int) Math.max(0, Math.min(totalChars, shown));
    }

    /** 再长也不拖过半分钟：铺字拖太久，聊天栏那一行和“开口倒计时”都要陪着等。 */
    public static final int MAX_DURATION_MS = 30_000;

    /**
     * 语音模式用：有音频就按音频时长，没有（TTS 关了/失败）就按字速。
     * 超过 {@link #MAX_DURATION_MS} 就压缩到上限，宁可比声音快一点也别一直吊着。
     */
    public static int planDurationMs(String text, int audioDurationMs, int cps) {
        int planned = audioDurationMs > 0 ? audioDurationMs : durationMs(text, cps);
        return Math.min(MAX_DURATION_MS, planned);
    }
}
