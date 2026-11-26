package cn.mcai.config;

import java.util.Locale;

/**
 * 模型接口预设。只是个“填表助手”：真正生效的仍然是 endpoint / model / apiKey，
 * 选预设会替换这三项，玩家仍可随意改。
 */
public enum ModelProvider {
    LOCAL("本地 llama.cpp", "http://127.0.0.1:8080/v1", "qwen3.5-9b-abliterated"),
    OPENAI("OpenAI", "https://api.openai.com/v1", "gpt-4o-mini"),
    DEEPSEEK("DeepSeek", "https://api.deepseek.com/v1", "deepseek-chat"),
    CUSTOM("自定义", "", "");

    private final String label;
    private final String defaultEndpoint;
    private final String defaultModel;

    ModelProvider(String label, String defaultEndpoint, String defaultModel) {
        this.label = label;
        this.defaultEndpoint = defaultEndpoint;
        this.defaultModel = defaultModel;
    }

    public String label() {
        return label;
    }

    public String defaultEndpoint() {
        return defaultEndpoint;
    }

    public String defaultModel() {
        return defaultModel;
    }

    /** 需要 API Key 的云端接口。 */
    public boolean needsApiKey() {
        return this == OPENAI || this == DEEPSEEK;
    }

    public static ModelProvider fromName(String name) {
        if (name == null || name.isBlank()) {
            return LOCAL;
        }
        String key = name.trim().toUpperCase(Locale.ROOT);
        for (ModelProvider provider : values()) {
            if (provider.name().equals(key)) {
                return provider;
            }
        }
        return CUSTOM;
    }

    public static String[] labels() {
        ModelProvider[] all = values();
        String[] labels = new String[all.length];
        for (int i = 0; i < all.length; i++) {
            labels[i] = all[i].label;
        }
        return labels;
    }
}
