package cn.mcai.ai;

import cn.mcai.config.TtsProvider;
import cn.mcai.config.TtsSettings;
import cn.mcai.config.TtsVoice;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;
import java.util.zip.GZIPOutputStream;

/**
 * GPT-SoVITS（api_v2.py）客户端：把一句话合成语音，转成 16 kHz 单声道 PCM 并压缩。
 *
 * <p>请求与音频转换全部在异步线程完成，不阻塞服务端 tick。</p>
 */
public final class TtsClient {

    public static final int TARGET_SAMPLE_RATE = 16_000;
    private static final int MAX_RAW_BYTES = 2_400_000;
    private static final Logger LOGGER = LoggerFactory.getLogger("mcai-tts");
    private static final Gson GSON = new Gson();

    /** 可直接发给客户端的语音：16 kHz 单声道 16-bit PCM 的 GZIP 包。 */
    public record Voice(byte[] pcmGzip, int sampleRate, int durationMs) {
    }

    private final HttpClient http;
    private final TtsSettings settings;
    private final int timeoutSeconds;
    private final String url;

    public TtsClient(TtsSettings settings, int timeoutSeconds) {
        this.settings = settings;
        this.timeoutSeconds = Math.max(10, timeoutSeconds);
        this.url = settings.provider() == TtsProvider.OPENAI
                ? settings.speechUrl() : settings.completionsUrl();
        this.http = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(5))
                .build();
    }

    public boolean usable() {
        return settings.usable();
    }

    /**
     * 切换音色：先加载 GPT 权重，再加载 SoVITS 权重。
     *
     * <p>两个接口都是同步加载，合起来通常要 2–8 秒，所以整个流程走异步，
     * 由调用方切回服务端线程再改配置。</p>
     */
    public CompletableFuture<Void> applyVoice(TtsVoice voice) {
        Objects.requireNonNull(voice, "voice");
        if (settings.provider() != TtsProvider.GPT_SOVITS) {
            return CompletableFuture.failedFuture(new IllegalStateException(
                    "当前语音接口不是 GPT-SoVITS，没有可切换的权重音色"));
        }
        if (!voice.usable()) {
            return CompletableFuture.failedFuture(
                    new IllegalArgumentException("音色缺少权重或参考音频"));
        }
        String root = settings.serviceRoot();
        return getJson(root + "/set_gpt_weights?weights_path=" + encode(voice.gptWeights()))
                .thenCompose(ignored -> getJson(
                        root + "/set_sovits_weights?weights_path=" + encode(voice.sovitsWeights())))
                .thenApply(ignored -> null);
    }

    private CompletableFuture<String> getJson(String target) {
        HttpRequest request;
        try {
            request = HttpRequest.newBuilder(URI.create(target))
                    .timeout(Duration.ofSeconds(Math.max(90, timeoutSeconds)))
                    .GET()
                    .build();
        } catch (RuntimeException e) {
            return CompletableFuture.failedFuture(e);
        }
        return http.sendAsync(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                .orTimeout(Math.max(90, timeoutSeconds) + 5L, TimeUnit.SECONDS)
                .thenApply(response -> {
                    if (response.statusCode() < 200 || response.statusCode() >= 300) {
                        throw new CompletionException(new IllegalStateException(
                                "切换权重失败 HTTP " + response.statusCode() + " "
                                        + trim(response.body(), 120)));
                    }
                    return response.body();
                });
    }

    private static String encode(String value) {
        return java.net.URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    public CompletableFuture<Voice> synthesize(String text) {
        String clean = normalize(text);
        if (clean.isEmpty()) {
            return CompletableFuture.failedFuture(new IllegalArgumentException("TTS 文本为空"));
        }

        HttpRequest request;
        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(timeoutSeconds))
                    .header("Content-Type", "application/json; charset=utf-8")
                    .POST(HttpRequest.BodyPublishers.ofString(requestJson(clean), StandardCharsets.UTF_8));
            if (!settings.apiKey().isBlank()) {
                builder.header("Authorization", "Bearer " + settings.apiKey());
            }
            request = builder.build();
        } catch (RuntimeException e) {
            return CompletableFuture.failedFuture(e);
        }

        long startedAt = System.nanoTime();
        return http.sendAsync(request, HttpResponse.BodyHandlers.ofByteArray())
                .orTimeout(timeoutSeconds + 5L, TimeUnit.SECONDS)
                .thenApply(response -> {
                    int status = response.statusCode();
                    byte[] body = response.body();
                    if (status < 200 || status >= 300) {
                        throw new CompletionException(new IllegalStateException("TTS HTTP " + status));
                    }
                    if (body == null || body.length < 44) {
                        throw new CompletionException(new IllegalStateException("TTS 返回的音频为空"));
                    }
                    byte[] pcm = convertTo16kMono(body);
                    int durationMs = (int) Math.round(pcm.length / 2.0 / TARGET_SAMPLE_RATE * 1000.0);
                    long costMs = (System.nanoTime() - startedAt) / 1_000_000L;
                    double rtf = costMs / (double) Math.max(1, durationMs);
                    if (settings.provider() == TtsProvider.OPENAI) {
                        LOGGER.info("合成 {} 字：音频 {} ms，耗时 {} ms，RTF {}（OpenAI 兼容，voice {}）",
                                clean.length(), durationMs, costMs,
                                String.format(java.util.Locale.ROOT, "%.2f", rtf),
                                settings.apiVoice());
                    } else {
                        LOGGER.info("合成 {} 字：音频 {} ms，耗时 {} ms，RTF {}（batch {}，steps {}，speed {}）",
                                clean.length(), durationMs, costMs,
                                String.format(java.util.Locale.ROOT, "%.2f", rtf),
                                settings.batchSize(), settings.sampleSteps(),
                                String.format(java.util.Locale.ROOT, "%.2f", settings.speed()));
                    }
                    return new Voice(gzip(pcm), TARGET_SAMPLE_RATE, durationMs);
                })
                .whenComplete((voice, error) -> {
                    if (error != null) {
                        Throwable cause = unwrap(error);
                        LOGGER.warn("TTS 合成失败: {}{}", cause.getClass().getSimpleName(),
                                cause.getMessage() == null ? "" : ": " + trim(cause.getMessage(), 120));
                    }
                });
    }

    /**
     * 预热：切音色或改完参数后先合成一句极短的词。
     *
     * <p>GPT-SoVITS 在换权重后的第一次推理要重新加载模型、提取参考音频特征，
     * 通常比后续慢好几倍。先烧一条，正式台词就不会卡在这一下。</p>
     */
    public CompletableFuture<Long> warmUp() {
        long startedAt = System.nanoTime();
        return synthesize("嗯，我在这儿。")
                .thenApply(voice -> (System.nanoTime() - startedAt) / 1_000_000L);
    }

    private String requestJson(String text) {
        if (settings.provider() == TtsProvider.OPENAI) {
            JsonObject api = new JsonObject();
            api.addProperty("model", settings.model());
            api.addProperty("input", text);
            api.addProperty("voice", settings.apiVoice());
            api.addProperty("response_format", "wav");
            api.addProperty("speed", settings.speed());
            return GSON.toJson(api);
        }
        JsonObject body = new JsonObject();
        body.addProperty("text", text);
        body.addProperty("text_lang", settings.textLang());
        body.addProperty("ref_audio_path", settings.refAudioPath());
        body.addProperty("prompt_lang", settings.promptLang());
        body.addProperty("prompt_text", settings.promptText());
        // cut5 + 并行批处理：长句会被按标点切开后同时推理，batch 越大越快（也更吃显存）
        body.addProperty("text_split_method", "cut5");
        body.addProperty("batch_size", settings.batchSize());
        body.addProperty("parallel_infer", true);
        // v2 模型会忽略 sample_steps，v3/v4 上它就是主要的速度开关
        body.addProperty("sample_steps", settings.sampleSteps());
        body.addProperty("top_k", 5);
        body.addProperty("media_type", "wav");
        body.addProperty("streaming_mode", false);
        body.addProperty("speed_factor", settings.speed());
        return GSON.toJson(body);
    }

    /** 任意 WAV 转 16 kHz 单声道 16-bit 小端 PCM。 */
    public static byte[] convertTo16kMono(byte[] wav) {
        try (AudioInputStream source = AudioSystem.getAudioInputStream(new ByteArrayInputStream(wav))) {
            AudioFormat target = new AudioFormat(TARGET_SAMPLE_RATE, 16, 1, true, false);
            try (AudioInputStream converted = AudioSystem.getAudioInputStream(target, source)) {
                byte[] pcm = converted.readAllBytes();
                if (pcm.length > MAX_RAW_BYTES) {
                    throw new IllegalStateException("TTS 音频过长");
                }
                return pcm;
            }
        } catch (Exception e) {
            throw new IllegalStateException("无法解码 TTS 音频: " + e.getClass().getSimpleName(), e);
        }
    }

    public static byte[] gzip(byte[] raw) {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream(Math.max(64, raw.length / 2));
        try (GZIPOutputStream gzip = new GZIPOutputStream(buffer)) {
            gzip.write(raw);
        } catch (IOException e) {
            throw new IllegalStateException("压缩音频失败", e);
        }
        return buffer.toByteArray();
    }

    public static String normalize(String text) {
        if (text == null) {
            return "";
        }
        String clean = text.replace('\n', ' ').replace('\r', ' ')
                .replaceAll("[ \\t]+", " ").strip();
        if (clean.length() > TtsSettings.MAX_TEXT_CHARS) {
            clean = clean.substring(0, TtsSettings.MAX_TEXT_CHARS);
        }
        return clean;
    }

    private static Throwable unwrap(Throwable error) {
        Throwable cause = error;
        while ((cause instanceof CompletionException
                || cause instanceof java.util.concurrent.ExecutionException)
                && cause.getCause() != null) {
            cause = cause.getCause();
        }
        return cause;
    }

    private static String trim(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max) + "…";
    }
}
