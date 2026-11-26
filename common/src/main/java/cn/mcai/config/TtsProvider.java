package cn.mcai.config;

import java.util.Locale;

/** 语音接口类型。 */
public enum TtsProvider {
    GPT_SOVITS("GPT-SoVITS"),
    OPENAI("OpenAI 兼容");

    private final String label;

    TtsProvider(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    public static TtsProvider fromName(String name) {
        if (name == null || name.isBlank()) {
            return GPT_SOVITS;
        }
        String key = name.trim().toUpperCase(Locale.ROOT);
        for (TtsProvider provider : values()) {
            if (provider.name().equals(key)) {
                return provider;
            }
        }
        return GPT_SOVITS;
    }

    public static String[] labels() {
        TtsProvider[] all = values();
        String[] labels = new String[all.length];
        for (int i = 0; i < all.length; i++) {
            labels[i] = all[i].label();
        }
        return labels;
    }
}
