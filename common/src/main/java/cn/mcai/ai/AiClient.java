package cn.mcai.ai;

import cn.mcai.config.McAiConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * OpenAI 兼容网关的异步客户端。
 *
 * <p>所有请求都走 {@link HttpClient#sendAsync}，返回 {@link CompletableFuture}，
 * 服务端线程只负责组装 JSON 和挂回调，不会阻塞在网络上。HTTP 非 2xx、
 * 超时、JSON 结构错误都会以 {@link AiException} 结束 future。</p>
 *
 * <p>日志只记录错误类型和简短原因，绝不记录 prompt、聊天正文或玩家真实昵称。</p>
 */
public final class AiClient {

    private static final Logger LOGGER = LoggerFactory.getLogger("mcai-ai");

    private final HttpClient http;
    private final String completionsUrl;
    private final String model;
    private final int timeoutSeconds;
    private final int defaultChatTokens;
    private final int defaultDecisionTokens;
    private final ThinkingLevel thinkingLevel;
    private final String apiKey;

    public AiClient(HttpClient http, String endpoint, String model, int timeoutSeconds,
                    int defaultChatTokens, int defaultDecisionTokens, ThinkingLevel thinkingLevel,
                    String apiKey) {
        this.http = Objects.requireNonNull(http, "http");
        this.completionsUrl = completionsUrl(requireText(endpoint, "endpoint"));
        this.model = requireText(model, "model");
        this.apiKey = apiKey == null ? "" : apiKey.strip();
        if (timeoutSeconds <= 0) {
            throw new IllegalArgumentException("timeoutSeconds 必须为正数");
        }
        this.timeoutSeconds = timeoutSeconds;
        this.defaultChatTokens = Math.max(16, defaultChatTokens);
        this.defaultDecisionTokens = Math.max(16, defaultDecisionTokens);
        this.thinkingLevel = thinkingLevel == null ? ThinkingLevel.MEDIUM : thinkingLevel;
        // 提前校验 URL，避免真正发请求时才炸
        URI.create(this.completionsUrl);
    }

    public AiClient(HttpClient http, String endpoint, String model, int timeoutSeconds,
                    int defaultChatTokens, int defaultDecisionTokens, ThinkingLevel thinkingLevel) {
        this(http, endpoint, model, timeoutSeconds, defaultChatTokens, defaultDecisionTokens,
                thinkingLevel, "");
    }

    public AiClient(HttpClient http, String endpoint, String model, int timeoutSeconds,
                    int defaultChatTokens, int defaultDecisionTokens) {
        this(http, endpoint, model, timeoutSeconds, defaultChatTokens, defaultDecisionTokens,
                ThinkingLevel.MEDIUM, "");
    }

    public ThinkingLevel thinkingLevel() {
        return thinkingLevel;
    }

    /** 用配置快照创建客户端（默认连接超时取 min(10s, 请求超时)）。 */
    public static AiClient fromConfig(McAiConfig.Snapshot config) {
        Objects.requireNonNull(config, "config");
        HttpClient http = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(Duration.ofSeconds(Math.min(10, config.requestTimeoutSeconds())))
                .build();
        return new AiClient(http, config.endpoint(), config.model(),
                config.requestTimeoutSeconds(), config.maxChatTokens(), config.maxDecisionTokens(),
                config.thinkingLevel(), config.apiKey());
    }

    public static AiClient fromConfig(McAiConfig config) {
        return fromConfig(Objects.requireNonNull(config, "config").snapshot());
    }

    /** 使用默认 HttpClient 与默认 token 上限。 */
    public static AiClient create(String endpoint, String model, int timeoutSeconds) {
        return create(endpoint, model, timeoutSeconds, ThinkingLevel.MEDIUM);
    }

    /** 使用默认 HttpClient 与默认 token 上限，并指定思考等级。 */
    public static AiClient create(String endpoint, String model, int timeoutSeconds,
                                  ThinkingLevel thinkingLevel) {
        HttpClient http = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(Math.min(10, timeoutSeconds)))
                .build();
        return new AiClient(http, endpoint, model, timeoutSeconds, 220, 180, thinkingLevel, "");
    }

    /** 测试连接用：可带面板里刚填、尚未保存的 Key。 */
    public static AiClient create(String endpoint, String model, int timeoutSeconds,
                                  ThinkingLevel thinkingLevel, String apiKey) {
        HttpClient http = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(Math.min(10, timeoutSeconds)))
                .build();
        return new AiClient(http, endpoint, model, timeoutSeconds, 220, 180, thinkingLevel, apiKey);
    }

    // ------------------------------------------------------------------ 普通聊天

    public CompletableFuture<String> complete(String system, List<AiMessage> messages) {
        return complete(system, messages, defaultChatTokens);
    }

    /** 普通聊天补全，返回 assistant 文本。聊天固定关闭思考，保证正文不为空且响应够快。 */
    public CompletableFuture<String> complete(String system, List<AiMessage> messages, int maxTokens) {
        String body = AiJson.chatRequest(model, system, messages, maxTokens, ThinkingLevel.OFF);
        return postJson(body).thenApply(AiJson::chatText);
    }

    /** 连接测试：发一次极短请求，返回模型原话，用于面板上验证接口是否可用。 */
    public CompletableFuture<String> ping() {
        String body = AiJson.chatRequest(model,
                "这是一次连接测试。只回复一个短语，不要解释，不要思考过程。",
                List.of(AiMessage.user("只回复：连接成功")), 32, ThinkingLevel.OFF);
        return postJson(body).thenApply(AiJson::chatText);
    }

    // ------------------------------------------------------------------ 决策

    public CompletableFuture<AiDecision> decide(String system, String user,
                                                List<String> candidateIds,
                                                List<PlayerRef> playerRefs) {
        return decide(system, user, candidateIds, playerRefs, defaultDecisionTokens);
    }

    /** 决策调用：强制 submit_decision 工具，解析结果并拒绝候选之外的 choiceId。 */
    public CompletableFuture<AiDecision> decide(String system, String user,
                                                List<String> candidateIds,
                                                List<PlayerRef> playerRefs,
                                                int maxTokens) {
        return decide(system, user, candidateIds, playerRefs, maxTokens, List.of());
    }

    /** 同上，另可把当前卷宗编号写进工具 schema，让模型选择是否翻开。 */
    public CompletableFuture<AiDecision> decide(String system, String user,
                                                List<String> candidateIds,
                                                List<PlayerRef> playerRefs,
                                                int maxTokens, List<String> dossierIds) {
        List<String> ids = candidateIds == null ? List.of()
                : candidateIds.stream().filter(Objects::nonNull).toList();
        List<PlayerRef> refs = playerRefs == null ? List.of()
                : playerRefs.stream().filter(Objects::nonNull).toList();
        List<String> dossiers = dossierIds == null ? List.of() : dossierIds;
        String body = AiJson.decisionRequest(model, system, user, ids, refs, maxTokens,
                thinkingLevel, 1_600, dossiers);
        return postJson(body)
                .thenApply(raw -> AiJson.decision(raw, ids))
                .handle((decision, error) -> {
                    Throwable cause = error == null ? null : unwrap(error);
                    if (!(cause instanceof AiException ai) || !ai.isTruncated()) {
                        if (error != null) {
                            throw new CompletionException(cause);
                        }
                        return CompletableFuture.completedFuture(decision);
                    }
                    // 模型在思考里来回比较，到上限还没提交。再让它想一次只会继续纠结，
                    // 所以重试时关掉思考、直接提交（几秒出结果；单次请求仍受 timeoutSeconds 约束）。
                    LOGGER.warn("裁决输出被截断（{}），改为不思考直接提交，重试一次", ai.getMessage());
                    String retry = AiJson.decisionRequest(model,
                            system + "\n\n" + TRUNCATED_NUDGE, user, ids, refs,
                            maxTokens + RETRY_EXTRA_TOKENS, ThinkingLevel.OFF, RETRY_TOKEN_CAP, dossiers);
                    return postJson(retry).thenApply(raw -> AiJson.decision(raw, ids));
                })
                .thenCompose(Function.identity());
    }

    /** 截断重试时追加到系统提示词末尾的提醒。 */
    private static final String TRUNCATED_NUDGE =
            "重要：你上一次因为在几个选项之间反复权衡，太长而被截断，没有提交决定。"
                    + "这一次不做任何推演，凭直觉立刻调用 submit_decision；宁可现在就定，也不要再犹豫。";

    private static final int RETRY_EXTRA_TOKENS = 1_200;
    private static final int RETRY_TOKEN_CAP = 2_200;

    // ------------------------------------------------------------------ 流式

    /**
     * 跑 SSE 的线程：读响应体是阻塞的，不能占着服务端线程，也不能占 HttpClient 的公共池。
     *
     * <p>守护线程 + 无上限：模型卡住不吐字时最多挂住一条线程，不影响游戏。</p>
     */
    private static final java.util.concurrent.ExecutorService STREAM_POOL =
            java.util.concurrent.Executors.newCachedThreadPool(runnable -> {
                Thread thread = new Thread(runnable, "mcai-sse");
                thread.setDaemon(true);
                return thread;
            });

    /**
     * 普通聊天补全（流式）：模型每多吐一点，就回调一次“**到此刻为止的全文**”。
     *
     * <p>回调给的是整段快照而不是增量：网络丢一片、重发一次、甚至中途清屏，都不会错位。
     * 服务端不支持流式（HTTP 错误/空流）时自动退回非流式，并先回调空串把屏幕清掉。</p>
     */
    public CompletableFuture<String> completeStream(String system, List<AiMessage> messages,
                                                    Consumer<String> onText) {
        return completeStream(system, messages, defaultChatTokens, onText);
    }

    public CompletableFuture<String> completeStream(String system, List<AiMessage> messages,
                                                    int maxTokens, Consumer<String> onText) {
        String body = AiJson.chatRequest(model, system, messages, maxTokens, ThinkingLevel.OFF, true);
        return streamJson(body, decoder -> {
                    if (onText != null) {
                        onText.accept(decoder.content());
                    }
                })
                .thenApply(decoder -> AiJson.chatTextFromStream(decoder.content(),
                        decoder.finishReason()))
                .handle((text, error) -> {
                    if (error == null) {
                        return CompletableFuture.completedFuture(text);
                    }
                    Throwable cause = unwrap(error);
                    LOGGER.warn("流式补全不可用，退回非流式: {}", brief(cause));
                    if (onText != null) {
                        onText.accept("");
                    }
                    return complete(system, messages, maxTokens);
                })
                .thenCompose(Function.identity());
    }

    /**
     * 决策调用（流式）：把工具参数里 {@code announcement} 的值边生成边回调出去。
     *
     * <p>裁决的台词不是普通正文，而是工具调用 JSON 里的一个字段，所以这里用
     * {@link JsonFieldTap} 从碎片化参数里实时抠字。解析失败/服务端不支持流式时退回
     * {@link #decide}，并在退回前回调空串清屏。</p>
     */
    public CompletableFuture<AiDecision> decideStream(String system, String user,
                                                      List<String> candidateIds,
                                                      List<PlayerRef> playerRefs,
                                                      int maxTokens, List<String> dossierIds,
                                                      Consumer<String> onText) {
        List<String> ids = candidateIds == null ? List.of()
                : candidateIds.stream().filter(Objects::nonNull).toList();
        List<PlayerRef> refs = playerRefs == null ? List.of()
                : playerRefs.stream().filter(Objects::nonNull).toList();
        List<String> dossiers = dossierIds == null ? List.of() : dossierIds;
        String body = AiJson.decisionRequest(model, system, user, ids, refs, maxTokens,
                thinkingLevel, 1_600, dossiers, true);
        JsonFieldTap tap = new JsonFieldTap("announcement");
        return streamJson(body, decoder -> {
                    if (onText != null) {
                        onText.accept(tap.update(decoder.toolArgs()));
                    }
                })
                .thenApply(decoder -> AiJson.decisionFromStream(decoder.toolArgs(),
                        decoder.content(), decoder.finishReason(), ids))
                .handle((decision, error) -> {
                    if (error == null) {
                        return CompletableFuture.completedFuture(decision);
                    }
                    Throwable cause = unwrap(error);
                    LOGGER.warn("流式裁决不可用，退回非流式: {}", brief(cause));
                    if (onText != null) {
                        onText.accept("");
                    }
                    return decide(system, user, ids, refs, maxTokens, dossiers);
                })
                .thenCompose(Function.identity());
    }

    /** 发一次流式请求，逐行喂给解码器；返回跑完的解码器。 */
    private CompletableFuture<SseDecoder> streamJson(String jsonBody, Consumer<SseDecoder> onUpdate) {
        HttpRequest request;
        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(completionsUrl))
                    .timeout(Duration.ofSeconds(timeoutSeconds))
                    .header("Content-Type", "application/json; charset=utf-8")
                    .header("Accept", "text/event-stream")
                    .POST(HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8));
            if (!apiKey.isBlank()) {
                builder.header("Authorization", "Bearer " + apiKey);
            }
            request = builder.build();
        } catch (RuntimeException e) {
            return CompletableFuture.failedFuture(new AiException("无法构造 AI 请求", e));
        }

        return http.sendAsync(request, HttpResponse.BodyHandlers.ofInputStream())
                .orTimeout(timeoutSeconds + 5L, TimeUnit.SECONDS)
                .thenApplyAsync(response -> {
                    int status = response.statusCode();
                    if (status < 200 || status >= 300) {
                        try {
                            response.body().close();
                        } catch (java.io.IOException ignored) {
                            // 关不掉也无所谓
                        }
                        throw new AiException(status, "AI 服务返回 HTTP " + status);
                    }
                    SseDecoder decoder = new SseDecoder();
                    try (BufferedReader reader = new BufferedReader(
                            new InputStreamReader(response.body(), StandardCharsets.UTF_8))) {
                        String line;
                        while ((line = reader.readLine()) != null) {
                            decoder.accept(line);
                            if (onUpdate != null) {
                                onUpdate.accept(decoder);
                            }
                        }
                    } catch (java.io.IOException e) {
                        throw new AiException("读取流式响应失败: "
                                + e.getClass().getSimpleName(), e);
                    }
                    if (decoder.chunks() == 0
                            && decoder.content().isEmpty() && decoder.toolArgs().isEmpty()) {
                        throw new AiException("AI 流式响应为空");
                    }
                    return decoder;
                }, STREAM_POOL)
                .orTimeout(2L * timeoutSeconds + 10L, TimeUnit.SECONDS);
    }

    // ------------------------------------------------------------------ 内部

    private CompletableFuture<String> postJson(String jsonBody) {
        HttpRequest request;
        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(completionsUrl))
                    .timeout(Duration.ofSeconds(timeoutSeconds))
                    .header("Content-Type", "application/json; charset=utf-8")
                    .header("Accept", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8));
            if (!apiKey.isBlank()) {
                builder.header("Authorization", "Bearer " + apiKey);
            }
            request = builder.build();
        } catch (RuntimeException e) {
            return CompletableFuture.failedFuture(new AiException("无法构造 AI 请求", e));
        }

        return http.sendAsync(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                .orTimeout(timeoutSeconds + 5L, TimeUnit.SECONDS)
                .handle((response, error) -> {
                    if (error != null) {
                        throw translate(error);
                    }
                    int status = response.statusCode();
                    if (status < 200 || status >= 300) {
                        throw new AiException(status, "AI 服务返回 HTTP " + status);
                    }
                    String body = response.body();
                    if (body == null || body.isBlank()) {
                        throw new AiException("AI 服务返回空响应");
                    }
                    return body;
                })
                .whenComplete((body, error) -> {
                    if (error != null) {
                        LOGGER.warn("AI 请求失败: {}", brief(error));
                    }
                    dumpMissedDecision(jsonBody, body, error);
                });
    }

    /** 设了这个环境变量，才会把“决策请求却没拿到工具调用”的请求与原始响应落盘，供排查提示词。 */
    private static final String DUMP_DIR = System.getenv("MCAI_DUMP_DIR");

    private static void dumpMissedDecision(String request, String body, Throwable error) {
        if (DUMP_DIR == null || DUMP_DIR.isBlank() || error != null
                || !request.contains("\"tool_choice\"") || body.contains("\"tool_calls\"")) {
            return;
        }
        try {
            Path dir = Path.of(DUMP_DIR);
            Files.createDirectories(dir);
            String stamp = Long.toString(System.currentTimeMillis());
            Files.writeString(dir.resolve("decision-miss-" + stamp + "-request.json"), request);
            Files.writeString(dir.resolve("decision-miss-" + stamp + "-response.json"), body);
            LOGGER.warn("已把没给出工具调用的裁决请求存到 {}", dir);
        } catch (RuntimeException | java.io.IOException e) {
            LOGGER.warn("写诊断文件失败: {}", brief(e));
        }
    }

    private AiException translate(Throwable error) {
        Throwable cause = unwrap(error);
        if (cause instanceof AiException ai) {
            return ai;
        }
        if (cause instanceof HttpTimeoutException || cause instanceof TimeoutException) {
            return new AiException("AI 请求超时（" + timeoutSeconds + " 秒）", cause);
        }
        if (cause instanceof ConnectException) {
            return new AiException("无法连接 AI 服务", cause);
        }
        return new AiException("AI 请求失败: " + cause.getClass().getSimpleName(), cause);
    }

    private static Throwable unwrap(Throwable error) {
        Throwable current = error;
        while ((current instanceof CompletionException || current instanceof ExecutionException)
                && current.getCause() != null) {
            current = current.getCause();
        }
        return current;
    }

    private static String brief(Throwable error) {
        Throwable cause = unwrap(error);
        String message = cause.getMessage();
        String reason = message == null ? "" : ": " + truncate(message, 160);
        return cause.getClass().getSimpleName() + reason;
    }

    private static String truncate(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max) + "…";
    }

    private static String completionsUrl(String endpoint) {
        String base = endpoint.trim();
        while (base.length() > 1 && base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        if (base.endsWith("/chat/completions")) {
            return base;
        }
        return base + "/chat/completions";
    }

    private static String requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " 不能为空");
        }
        return value.trim();
    }
}
