package cn.mcai.config;

/**
 * AI 台词的显示方式。
 *
 * <p>0.12.0 起台词不再“啪”地整段落进聊天栏，而是像在说话一样一个字一个字铺开。</p>
 */
public enum OutputMode {
    /** 老样子：整句直接显示（最省事、也最不容易出岔子）。 */
    OFF("直接显示"),
    /** 跟着模型吐字的节奏铺开：模型写到哪，屏幕上就出到哪，不等语音。 */
    STREAM("跟随模型流式"),
    /** 等语音合成好，按音频时长（或固定字速）匀速铺开，字和声音同步。 */
    VOICE_SYNC("等语音后匀速");

    private final String label;

    OutputMode(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    public static OutputMode fromName(String name) {
        if (name == null) {
            return OFF;
        }
        for (OutputMode mode : values()) {
            if (mode.name().equalsIgnoreCase(name.strip())) {
                return mode;
            }
        }
        return OFF;
    }
}
