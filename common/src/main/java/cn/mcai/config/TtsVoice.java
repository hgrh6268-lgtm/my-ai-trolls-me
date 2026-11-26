package cn.mcai.config;

/**
 * 一套可切换的音色：GPT 权重、SoVITS 权重、参考音频与其对应文本。
 *
 * <p>GPT-SoVITS 的音色由权重决定，参考音频只负责语气与音质，
 * 所以切换音色必须同时换权重和参考音频，缺一不可。</p>
 */
public record TtsVoice(
        String name,
        String gptWeights,
        String sovitsWeights,
        String refAudioPath,
        String promptText
) {
    public static final int MAX_NAME_LENGTH = 32;

    public TtsVoice {
        name = name == null ? "" : name.trim();
        gptWeights = gptWeights == null ? "" : gptWeights.trim();
        sovitsWeights = sovitsWeights == null ? "" : sovitsWeights.trim();
        refAudioPath = refAudioPath == null ? "" : refAudioPath.trim();
        promptText = promptText == null ? "" : promptText.trim();
        if (name.length() > MAX_NAME_LENGTH) {
            name = name.substring(0, MAX_NAME_LENGTH);
        }
    }

    /** 能否直接用于合成：三项路径与参考文本都不为空。 */
    public boolean usable() {
        return !name.isBlank() && !gptWeights.isBlank() && !sovitsWeights.isBlank()
                && !refAudioPath.isBlank() && !promptText.isBlank();
    }

    /** 按名称或参考音频路径匹配，忽略大小写与首尾空白。 */
    public boolean matches(String key) {
        if (key == null || key.isBlank()) {
            return false;
        }
        String value = key.trim();
        return name.equalsIgnoreCase(value)
                || refAudioPath.equalsIgnoreCase(value)
                || refAudioPath.replace('\\', '/').equalsIgnoreCase(value.replace('\\', '/'));
    }
}
