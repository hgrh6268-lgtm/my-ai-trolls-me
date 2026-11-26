package cn.mcai.config;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * 语音合成设置，支持两类接口：
 *
 * <ul>
 *   <li>{@link TtsProvider#GPT_SOVITS}：本机 api_v2.py，按音色加载权重，用参考音频克隆音色；</li>
 *   <li>{@link TtsProvider#OPENAI}：OpenAI 兼容的 {@code /v1/audio/speech}，用固定音色名。</li>
 * </ul>
 *
 * <p>{@code voices} 是 GPT-SoVITS 的可选音色列表；{@code voice} 记录当前音色名。
 * OpenAI 那边用 {@code apiVoice}（alloy/echo/nova…）。</p>
 */
public record TtsSettings(
        boolean enabled,
        TtsProvider provider,
        String endpoint,
        String apiKey,
        String model,
        String apiVoice,
        String refAudioPath,
        String promptText,
        String promptLang,
        String textLang,
        double speed,
        int batchSize,
        int sampleSteps,
        String voice,
        List<TtsVoice> voices,
        int volumePercent,
        /** 用户自己选定的音色目录；空串表示“还没选，不扫描”。 */
        String voiceRoot
) {
    public static final String DEFAULT_ENDPOINT = "http://127.0.0.1:9880";
    public static final String DEFAULT_OPENAI_ENDPOINT = "https://api.openai.com/v1";
    public static final String DEFAULT_OPENAI_MODEL = "tts-1";
    public static final String DEFAULT_OPENAI_VOICE = "alloy";
    /** 参考音频没有内置路径：由面板的“音色”列表或用户自己填写，避免把作者机器路径写死。 */
    public static final String DEFAULT_REF_AUDIO = "";
    public static final String DEFAULT_PROMPT_TEXT = "你好，能听清吗？";
    /** 默认音色名由版本分支决定：特供版是本机常用音色，基础版留空。 */
    public static final String DEFAULT_VOICE = cn.mcai.edition.EditionFlavor.defaultVoiceName();
    /** 音色目录也由版本分支给初值：特供版沿用本机目录，基础版为空（等用户自己选）。 */
    public static final String DEFAULT_VOICE_ROOT = cn.mcai.edition.EditionFlavor.defaultVoiceRoot();
    public static final int MAX_VOICE_ROOT = 240;
    public static final int MAX_TEXT_CHARS = 120;
    public static final int MAX_VOICES = 32;
    public static final int MAX_API_KEY_LENGTH = 200;
    public static final int MIN_VOLUME = 0;
    public static final int MAX_VOLUME = 100;
    public static final int DEFAULT_VOLUME = 85;
    public static final double MIN_SPEED = 0.5;
    public static final double MAX_SPEED = 2.0;
    public static final int MIN_BATCH_SIZE = 1;
    public static final int MAX_BATCH_SIZE = 32;
    public static final int DEFAULT_BATCH_SIZE = 16;
    public static final int MIN_SAMPLE_STEPS = 4;
    public static final int MAX_SAMPLE_STEPS = 64;
    public static final int DEFAULT_SAMPLE_STEPS = 16;

    public TtsSettings {
        provider = provider == null ? TtsProvider.GPT_SOVITS : provider;
        endpoint = endpoint == null || endpoint.isBlank() ? DEFAULT_ENDPOINT : endpoint.trim();
        apiKey = apiKey == null ? "" : apiKey.strip();
        model = model == null || model.isBlank() ? DEFAULT_OPENAI_MODEL : model.trim();
        apiVoice = apiVoice == null || apiVoice.isBlank() ? DEFAULT_OPENAI_VOICE : apiVoice.trim();
        refAudioPath = refAudioPath == null ? "" : refAudioPath.trim();
        promptText = promptText == null ? "" : promptText.trim();
        promptLang = promptLang == null || promptLang.isBlank() ? "zh" : promptLang.trim();
        textLang = textLang == null || textLang.isBlank() ? "zh" : textLang.trim();
        speed = Math.max(MIN_SPEED, Math.min(MAX_SPEED, speed));
        batchSize = Math.max(MIN_BATCH_SIZE, Math.min(MAX_BATCH_SIZE, batchSize));
        sampleSteps = Math.max(MIN_SAMPLE_STEPS, Math.min(MAX_SAMPLE_STEPS, sampleSteps));
        voice = voice == null ? "" : voice.trim();
        voices = voices == null ? List.of() : List.copyOf(voices);
        volumePercent = Math.max(MIN_VOLUME, Math.min(MAX_VOLUME, volumePercent));
        voiceRoot = voiceRoot == null ? "" : voiceRoot.strip();
        if (voiceRoot.length() > MAX_VOICE_ROOT) {
            voiceRoot = voiceRoot.substring(0, MAX_VOICE_ROOT);
        }
    }

    public static TtsSettings defaults() {
        return new TtsSettings(false, TtsProvider.GPT_SOVITS, DEFAULT_ENDPOINT, "", "",
                DEFAULT_OPENAI_VOICE, DEFAULT_REF_AUDIO, DEFAULT_PROMPT_TEXT, "zh", "zh", 1.0,
                DEFAULT_BATCH_SIZE, DEFAULT_SAMPLE_STEPS, DEFAULT_VOICE, List.of(),
                DEFAULT_VOLUME, DEFAULT_VOICE_ROOT);
    }

    public TtsSettings withEnabled(boolean value) {
        return new TtsSettings(value, provider, endpoint, apiKey, model, apiVoice, refAudioPath,
                promptText, promptLang, textLang, speed, batchSize, sampleSteps, voice, voices,
                volumePercent, voiceRoot);
    }

    /** 换上一组音色：参考音频、朗读文本与名称一起替换，并切回 GPT-SoVITS。 */
    public TtsSettings withVoice(TtsVoice target) {
        Objects.requireNonNull(target, "target");
        return new TtsSettings(enabled, TtsProvider.GPT_SOVITS, endpoint, apiKey, model, apiVoice,
                target.refAudioPath(), target.promptText(), promptLang, textLang, speed,
                batchSize, sampleSteps, target.name(), voices, volumePercent, voiceRoot);
    }

    public TtsSettings withVoices(List<TtsVoice> next) {
        return new TtsSettings(enabled, provider, endpoint, apiKey, model, apiVoice, refAudioPath,
                promptText, promptLang, textLang, speed, batchSize, sampleSteps, voice, next,
                volumePercent, voiceRoot);
    }

    public TtsSettings withVoiceName(String name) {
        return new TtsSettings(enabled, provider, endpoint, apiKey, model, apiVoice, refAudioPath,
                promptText, promptLang, textLang, speed, batchSize, sampleSteps, name, voices,
                volumePercent, voiceRoot);
    }

    /** 调整合成参数：语速、并行批大小、采样步数。 */
    public TtsSettings withTuning(double newSpeed, int newBatchSize, int newSampleSteps) {
        return new TtsSettings(enabled, provider, endpoint, apiKey, model, apiVoice, refAudioPath,
                promptText, promptLang, textLang, newSpeed, newBatchSize, newSampleSteps, voice,
                voices, volumePercent, voiceRoot);
    }

    public TtsSettings withVolume(int percent) {
        return new TtsSettings(enabled, provider, endpoint, apiKey, model, apiVoice, refAudioPath,
                promptText, promptLang, textLang, speed, batchSize, sampleSteps, voice, voices,
                percent, voiceRoot);
    }

    /** 面板保存语音接口设置。 */
    public TtsSettings withApi(TtsProvider newProvider, String newEndpoint, String newApiKey,
                               String newModel, String newApiVoice, int newVolume,
                               boolean newEnabled) {
        return new TtsSettings(newEnabled, newProvider, newEndpoint, newApiKey, newModel,
                newApiVoice, refAudioPath, promptText, promptLang, textLang, speed, batchSize,
                sampleSteps, voice, voices, newVolume, voiceRoot);
    }

    /** 换一个音色目录（扫描结果由调用方决定是否一起换）。 */
    public TtsSettings withVoiceRoot(String root) {
        return new TtsSettings(enabled, provider, endpoint, apiKey, model, apiVoice, refAudioPath,
                promptText, promptLang, textLang, speed, batchSize, sampleSteps, voice, voices,
                volumePercent, root);
    }

    /** 按名称或参考音频路径查找音色。 */
    public TtsVoice findVoice(String key) {
        if (key == null || key.isBlank()) {
            return null;
        }
        for (TtsVoice candidate : voices) {
            if (candidate.matches(key)) {
                return candidate;
            }
        }
        return null;
    }

    /** 当前生效的音色；未登记时返回 {@code null}。 */
    public TtsVoice activeVoice() {
        TtsVoice found = findVoice(voice);
        if (found != null) {
            return found;
        }
        return findVoice(refAudioPath);
    }

    /** 面板展示用名称。 */
    public String activeVoiceName() {
        TtsVoice found = activeVoice();
        if (found != null) {
            return found.name();
        }
        if (provider == TtsProvider.OPENAI) {
            return apiVoice;
        }
        return voice.isBlank() ? DEFAULT_VOICE : voice;
    }

    /** 可用性：开启、地址不为空；GPT-SoVITS 还必须有参考音频。 */
    public boolean usable() {
        if (!enabled || endpoint.isBlank()) {
            return false;
        }
        return provider == TtsProvider.OPENAI || !refAudioPath.isBlank();
    }

    /** GPT-SoVITS 的 /tts 地址。 */
    public String completionsUrl() {
        String base = trimSlash(endpoint);
        return base.endsWith("/tts") ? base : base + "/tts";
    }

    /** OpenAI 兼容的 /audio/speech 地址。 */
    public String speechUrl() {
        String base = trimSlash(endpoint);
        if (base.endsWith("/audio/speech")) {
            return base;
        }
        return base + "/audio/speech";
    }

    /** 服务根地址，用于 /set_gpt_weights、/set_sovits_weights。 */
    public String serviceRoot() {
        String base = trimSlash(endpoint);
        if (base.endsWith("/tts")) {
            base = base.substring(0, base.length() - 4);
        }
        return base;
    }

    private static String trimSlash(String raw) {
        String base = Objects.requireNonNull(raw).trim();
        while (base.length() > 1 && base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return base;
    }

    public static String normalizeApiVoice(String raw) {
        if (raw == null || raw.isBlank()) {
            return DEFAULT_OPENAI_VOICE;
        }
        String value = raw.trim().toLowerCase(Locale.ROOT);
        return value.length() > 40 ? value.substring(0, 40) : value;
    }
}
