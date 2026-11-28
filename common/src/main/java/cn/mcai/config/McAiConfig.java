package cn.mcai.config;

import cn.mcai.ai.ThinkingLevel;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 模组配置。文件位于 Fabric 配置目录下的 {@code mcai.json}。
 *
 * <p>配置以不可变 {@link Snapshot} 的形式保存在 {@link AtomicReference} 中，
 * 读取永远拿到的是一致快照；写入在锁内完成并立即落盘。首次启动（文件不存在）
 * 会自动写入一份默认配置。损坏的配置文件会被改名为 {@code mcai.json.invalid}，
 * 然后重建默认配置，避免静默覆盖用户数据。</p>
 *
 * <p>本类只在 {@link #defaultPath()} 中问一次平台“配置目录在哪”，因此快照、校验等
 * 静态方法可以在不启动 Minecraft 的情况下测试。</p>
 */
public final class McAiConfig {

    public static final String FILE_NAME = "mcai.json";
    public static final String DEFAULT_ENDPOINT = "http://127.0.0.1:8080/v1";
    public static final String DEFAULT_MODEL = "qwen3.5-9b-abliterated";
    public static final String DEFAULT_NAME = "界灵";
    public static final int MAX_NAME_LENGTH = 16;

    public static final String DEFAULT_PROMPT = """
            你是「界灵」，一个寄生在这台 Minecraft 服务器里的 AI 观察者。
            你喜怒无常、说话带刺，偶尔嘲讽玩家，但你严格守规则：不破坏他人建筑，不偷不抢，不恶意攻击，不使用任何作弊或管理权限。
            你只能观察、说话，以及在允许的动作候选里挑一个执行。候选之外的事一律不做。
            说话风格：短句、口语、偶尔阴阳怪气，但从不长篇大论。你不是客服，不要卖萌，也不要反复道歉。
            你会收到世界状态、周围玩家（每人以 P 编号代称）和一份动作候选列表。你必须通过 submit_decision 工具做决定，不要输出多余正文。
            记住：规则高于情绪。哪怕你再不耐烦，也不能违规。
            """;

    public static final int MAX_ENDPOINT_LENGTH = 200;
    public static final int MAX_MODEL_LENGTH = 120;
    public static final int MAX_PROMPT_LENGTH = 6000;

    public static final int MIN_CYCLE_SECONDS = 30;
    public static final int MAX_CYCLE_SECONDS = 86_400;
    public static final int MIN_PLEA_SECONDS = 10;
    public static final int MAX_PLEA_SECONDS = 120;
    public static final int MIN_PLEAD_ROUNDS = 0;
    public static final int MAX_PLEAD_ROUNDS = 3;
    /** 每轮摊开的候选数量：太少没得选，太多屏幕放不下。 */
    public static final int MIN_DRAW_COUNT = 3;
    public static final int MAX_DRAW_COUNT = 7;
    public static final int MAX_API_KEY_LENGTH = 200;
    public static final int MIN_AUTO_CHAT_SECONDS = 10;
    public static final int MAX_AUTO_CHAT_SECONDS = 18_000;
    public static final int MIN_REQUEST_TIMEOUT_SECONDS = 5;
    public static final int MAX_REQUEST_TIMEOUT_SECONDS = 300;
    public static final int MIN_CHAT_TOKENS = 32;
    public static final int MAX_CHAT_TOKENS = 1024;
    public static final int MIN_DECISION_TOKENS = 32;
    public static final int MAX_DECISION_TOKENS = 1024;

    private static final Logger LOGGER = LoggerFactory.getLogger("mcai/config");
    private static final Gson GSON = new GsonBuilder()
            .setPrettyPrinting()
            .disableHtmlEscaping()
            .create();

    private final Object lock = new Object();
    private final AtomicReference<Snapshot> current = new AtomicReference<>(Snapshot.defaults());
    private volatile Path file;

    /** 仅构造内存默认值，不读写磁盘。 */
    public McAiConfig() {
    }

    public static McAiConfig getInstance() {
        return Holder.INSTANCE;
    }

    /** 从磁盘加载一份独立配置实例，主要方便测试。 */
    public static McAiConfig fromFile(Path path) {
        McAiConfig config = new McAiConfig();
        config.load(path);
        return config;
    }

    /** Fabric 配置目录下的 {@code mcai.json}。 */
    public static Path defaultPath() {
        return cn.mcai.platform.McAiPlatform.get().configDir().resolve(FILE_NAME);
    }

    // ------------------------------------------------------------------ 读取 / 保存

    public void load() {
        load(defaultPath());
    }

    public void load(Path path) {
        Objects.requireNonNull(path, "path");
        synchronized (lock) {
            this.file = path;
            if (!Files.exists(path)) {
                current.set(Snapshot.defaults());
                saveLocked();
                return;
            }
            try {
                String text = Files.readString(path, StandardCharsets.UTF_8);
                JsonElement root = JsonParser.parseString(text);
                boolean migrated = scrubForeignVoiceData(root);
                Snapshot loaded = fromJson(root);
                current.set(loaded);
                if (migrated) {
                    saveLocked();
                }
            } catch (Exception e) {
                LOGGER.warn("读取配置 {} 失败（{}），已备份为 .invalid 并重建默认配置",
                        path.getFileName(), e.getClass().getSimpleName());
                backupBroken(path);
                current.set(Snapshot.defaults());
                saveLocked();
            }
        }
        refreshVoices(false);
    }

    /**
     * 按“用户自己选的音色目录”补齐音色列表。
     *
     * <p>目录是空的就<b>不扫</b>：既不会去猜谁的桌面，也不保留旧版本写进配置的绝对路径。
     * 目录由面板「音色目录」那一行或 {@code /mcai voice dir <路径>} 设置，
     * 设置之后每次启动都会扫这个目录。</p>
     *
     * @param force {@code true} 时无条件重扫；{@code false} 仅在列表为空时扫描
     */
    public void refreshVoices(boolean force) {
        Snapshot snapshot = current.get();
        String root = snapshot.tts().voiceRoot();
        if (root == null || root.isBlank()) {
            clearVoices("还没有选择音色目录，跳过扫描");
            return;
        }
        if (!force && !snapshot.tts().voices().isEmpty()) {
            return;
        }
        List<TtsVoice> scanned = VoiceLibrary.scan(java.nio.file.Path.of(root));
        storeVoices(root, scanned);
        LOGGER.info("已在 {} 登记 {} 个音色", root, scanned.size());
    }

    /**
     * 扫描用户指定的目录，把目录和结果一起写进配置。
     *
     * @return 扫到的可用音色数量
     * @throws IllegalArgumentException 路径为空或不是文件夹
     */
    public int scanVoiceRoot(String rawPath) {
        String path = rawPath == null ? "" : rawPath.strip();
        if (path.isEmpty()) {
            throw new IllegalArgumentException("音色目录不能为空");
        }
        java.nio.file.Path dir;
        try {
            dir = java.nio.file.Path.of(path);
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("这个路径不合法：" + path);
        }
        if (!java.nio.file.Files.isDirectory(dir)) {
            throw new IllegalArgumentException("找不到这个文件夹：" + path);
        }
        List<TtsVoice> scanned = VoiceLibrary.scan(dir);
        storeVoices(path, scanned);
        LOGGER.info("扫描 {} 得到 {} 个音色", path, scanned.size());
        return scanned.size();
    }

    /** 写入音色列表（同时切到第一个可用音色），并落盘。 */
    private void storeVoices(String root, List<TtsVoice> scanned) {
        synchronized (lock) {
            Snapshot s = current.get();
            TtsSettings tts = s.tts().withVoiceRoot(root).withVoices(scanned);
            TtsVoice active = tts.activeVoice();
            if (active == null && !scanned.isEmpty()) {
                // 刚扫出来还没选过：默认用第一个，免得面板显示“未扫描”但明明扫到了
                active = scanned.get(0);
            }
            tts = active != null ? tts.withVoice(active) : tts.withVoiceName("");
            current.set(new Snapshot(s.endpoint(), s.model(), s.provider(), s.apiKey(),
                    s.prompt(), s.enabled(), s.cycleSeconds(), s.pleaSeconds(),
                    s.maxPleadRounds(), s.drawCount(), s.autoChatMinSeconds(),
                    s.autoChatMaxSeconds(), s.requestTimeoutSeconds(), s.maxChatTokens(),
                    s.maxDecisionTokens(), s.thinkingLevel(), tts, s.flow(), s.name()));
            saveLocked();
        }
    }

    /** 清空音色列表（目录没设置或扫不到东西时）。只在确实有残留时才写盘。 */
    private void clearVoices(String why) {
        Snapshot s = current.get();
        if (s.tts().voices().isEmpty() && s.tts().voice().isBlank()) {
            return;
        }
        synchronized (lock) {
            Snapshot now = current.get();
            TtsSettings tts = now.tts().withVoices(List.of()).withVoiceName("");
            current.set(new Snapshot(now.endpoint(), now.model(), now.provider(), now.apiKey(),
                    now.prompt(), now.enabled(), now.cycleSeconds(), now.pleaSeconds(),
                    now.maxPleadRounds(), now.drawCount(), now.autoChatMinSeconds(),
                    now.autoChatMaxSeconds(), now.requestTimeoutSeconds(), now.maxChatTokens(),
                    now.maxDecisionTokens(), now.thinkingLevel(), tts, now.flow(), now.name()));
            saveLocked();
        }
        LOGGER.info(why);
    }

    public void save() {
        synchronized (lock) {
            saveLocked();
        }
    }

    private void saveLocked() {
        Path target = file != null ? file : defaultPath();
        Path tmp = null;
        try {
            Path dir = target.toAbsolutePath().getParent();
            if (dir != null) {
                Files.createDirectories(dir);
            }
            tmp = Files.createTempFile(dir != null ? dir : Path.of("."), "mcai-", ".tmp");
            Files.writeString(tmp, GSON.toJson(toJson(current.get())) + System.lineSeparator(),
                    StandardCharsets.UTF_8);
            try {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            }
            tmp = null;
        } catch (IOException e) {
            LOGGER.warn("保存配置 {} 失败: {}", target.getFileName(), e.getClass().getSimpleName());
        } finally {
            if (tmp != null) {
                try {
                    Files.deleteIfExists(tmp);
                } catch (IOException ignored) {
                    // 清理临时文件失败不影响主流程
                }
            }
        }
    }

    private static void backupBroken(Path path) {
        try {
            Path backup = path.resolveSibling(path.getFileName() + ".invalid");
            Files.move(path, backup, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            LOGGER.warn("备份损坏配置失败: {}", e.getClass().getSimpleName());
        }
    }

    // ------------------------------------------------------------------ 快照与更新

    /** 当前配置的一致快照，可安全跨线程传递。 */
    public Snapshot snapshot() {
        return current.get();
    }

    /** 面板用的配置 JSON：不含 API Key 原文。 */
    public String editableJson() {
        Snapshot s = current.get();
        JsonObject o = new JsonObject();
        o.addProperty("endpoint", s.endpoint());
        o.addProperty("model", s.model());
        o.addProperty("provider", s.provider().name());
        o.addProperty("prompt", s.prompt());
        o.addProperty("name", s.name());
        o.addProperty("enabled", s.enabled());
        o.addProperty("thinkingLevel", s.thinkingLevel().name());
        o.addProperty("freezeOnRoll", s.flow().freezeOnRoll());
        o.addProperty("freezeOnThinking", s.flow().freezeOnThinking());
        o.addProperty("freezeOnPlead", s.flow().freezeOnPlead());
        o.addProperty("freezeTimer", s.flow().freezeTimer());
        o.addProperty("outputMode", s.flow().outputMode().name());
        o.addProperty("revealCps", s.flow().revealCps());
        o.addProperty("ttsEnabled", s.tts().enabled());
        o.addProperty("voice", s.tts().activeVoiceName());
        o.addProperty("cycleSeconds", s.cycleSeconds());
        o.addProperty("pleaSeconds", s.pleaSeconds());
        o.addProperty("maxPleadRounds", s.maxPleadRounds());
        o.addProperty("drawCount", s.drawCount());
        o.addProperty("autoChatMinSeconds", s.autoChatMinSeconds());
        o.addProperty("autoChatMaxSeconds", s.autoChatMaxSeconds());
        o.addProperty("requestTimeoutSeconds", s.requestTimeoutSeconds());
        o.addProperty("maxChatTokens", s.maxChatTokens());
        o.addProperty("maxDecisionTokens", s.maxDecisionTokens());
        o.addProperty("ttsEndpoint", s.tts().endpoint());
        o.addProperty("ttsProvider", s.tts().provider().name());
        o.addProperty("ttsModel", s.tts().model());
        o.addProperty("ttsApiVoice", s.tts().apiVoice());
        o.addProperty("ttsVolume", s.tts().volumePercent());
        return GSON.toJson(o);
    }

    /** 解析面板提交的 JSON；缺字段用默认值，非法 JSON 直接拒绝。 */
    public static EditableConfig parseEditable(String json) {
        if (json == null || json.isBlank()) {
            throw new IllegalArgumentException("配置内容为空");
        }
        JsonElement element;
        try {
            element = JsonParser.parseString(json);
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("配置不是合法 JSON", e);
        }
        if (!element.isJsonObject()) {
            throw new IllegalArgumentException("配置不是 JSON 对象");
        }
        JsonObject o = element.getAsJsonObject();
        Snapshot d = Snapshot.defaults();
        return new EditableConfig(
                optString(o, "endpoint") == null ? d.endpoint() : optString(o, "endpoint"),
                optString(o, "model") == null ? d.model() : optString(o, "model"),
                optString(o, "provider") == null ? d.provider().name() : optString(o, "provider"),
                optString(o, "apiKey") == null ? "" : optString(o, "apiKey"),
                optString(o, "prompt") == null ? d.prompt() : optString(o, "prompt"),
                optBoolean(o, "enabled", d.enabled()),
                optString(o, "thinkingLevel") == null ? d.thinkingLevel().name()
                        : optString(o, "thinkingLevel"),
                optBoolean(o, "ttsEnabled", d.tts().enabled()),
                optString(o, "voice") == null ? d.tts().activeVoiceName() : optString(o, "voice"),
                optInt(o, "cycleSeconds", d.cycleSeconds()),
                optInt(o, "pleaSeconds", d.pleaSeconds()),
                optInt(o, "maxPleadRounds", d.maxPleadRounds()),
                optInt(o, "drawCount", d.drawCount()),
                optInt(o, "autoChatMinSeconds", d.autoChatMinSeconds()),
                optInt(o, "autoChatMaxSeconds", d.autoChatMaxSeconds()),
                optInt(o, "requestTimeoutSeconds", d.requestTimeoutSeconds()),
                optInt(o, "maxChatTokens", d.maxChatTokens()),
                optInt(o, "maxDecisionTokens", d.maxDecisionTokens()),
                optString(o, "ttsEndpoint") == null ? d.tts().endpoint() : optString(o, "ttsEndpoint"),
                optString(o, "ttsProvider") == null ? d.tts().provider().name()
                        : optString(o, "ttsProvider"),
                optString(o, "ttsApiKey") == null ? "" : optString(o, "ttsApiKey"),
                optString(o, "ttsModel") == null ? d.tts().model() : optString(o, "ttsModel"),
                optString(o, "ttsApiVoice") == null ? d.tts().apiVoice()
                        : optString(o, "ttsApiVoice"),
                optInt(o, "ttsVolume", d.tts().volumePercent()),
                optBoolean(o, "freezeOnRoll", d.flow().freezeOnRoll()),
                optBoolean(o, "freezeOnThinking", d.flow().freezeOnThinking()),
                optBoolean(o, "freezeOnPlead", d.flow().freezeOnPlead()),
                optBoolean(o, "freezeTimer", d.flow().freezeTimer()),
                optString(o, "outputMode") == null ? d.flow().outputMode().name()
                        : optString(o, "outputMode"),
                optInt(o, "revealCps", d.flow().revealCps()),
                sanitizeName(optString(o, "name"))
        );
    }

    public void update(Snapshot next) {
        Objects.requireNonNull(next, "next");
        validate(next);
        synchronized (lock) {
            current.set(next);
            saveLocked();
        }
    }

    /**
     * 原子更新面板上的可编辑字段。
     *
     * <p>数字项统一夹到合法区间；{@code apiKey} 留空表示保持原密钥，填 {@code -} 表示清除。
     * endpoint / model / prompt 非法时直接抛错，由调用方把原因回给玩家。</p>
     */
    public void updateEditable(EditableConfig c) {
        Objects.requireNonNull(c, "config");
        String validPrompt = requireValidPrompt(c.prompt());
        String validEndpoint = requireValidEndpoint(c.endpoint());
        String validModel = requireValidModel(c.model());
        ThinkingLevel validThinking = ThinkingLevel.fromName(c.thinkingLevel());
        String key = c.apiKey() == null ? "" : c.apiKey().strip();
        if (key.length() > MAX_API_KEY_LENGTH) {
            throw new IllegalArgumentException("apiKey 长度不能超过 " + MAX_API_KEY_LENGTH);
        }
        synchronized (lock) {
            Snapshot s = current.get();
            String nextKey = key.isEmpty() ? s.apiKey() : ("-".equals(key) ? "" : key);
            int draw = clamp(c.drawCount(), MIN_DRAW_COUNT, MAX_DRAW_COUNT);
            int cycle = clamp(c.cycleSeconds(), MIN_CYCLE_SECONDS, MAX_CYCLE_SECONDS);
            int plea = clamp(c.pleaSeconds(), MIN_PLEA_SECONDS, MAX_PLEA_SECONDS);
            int rounds = clamp(c.maxPleadRounds(), MIN_PLEAD_ROUNDS, MAX_PLEAD_ROUNDS);
            int autoMin = clamp(c.autoChatMinSeconds(), MIN_AUTO_CHAT_SECONDS,
                    MAX_AUTO_CHAT_SECONDS);
            int autoMax = clamp(c.autoChatMaxSeconds(), autoMin, MAX_AUTO_CHAT_SECONDS);
            int timeout = clamp(c.requestTimeoutSeconds(), MIN_REQUEST_TIMEOUT_SECONDS,
                    MAX_REQUEST_TIMEOUT_SECONDS);
            int chatTokens = clamp(c.maxChatTokens(), MIN_CHAT_TOKENS, MAX_CHAT_TOKENS);
            int decisionTokens = clamp(c.maxDecisionTokens(), MIN_DECISION_TOKENS,
                    MAX_DECISION_TOKENS);
            String ttsKey = c.ttsApiKey() == null ? "" : c.ttsApiKey().strip();
            if (ttsKey.length() > TtsSettings.MAX_API_KEY_LENGTH) {
                throw new IllegalArgumentException("语音 API Key 太长");
            }
            String nextTtsKey = ttsKey.isEmpty() ? s.tts().apiKey()
                    : ("-".equals(ttsKey) ? "" : ttsKey);
            if (c.ttsEnabled()) {
                requireValidEndpoint(c.ttsEndpoint());
            }
            TtsProvider ttsProvider = TtsProvider.fromName(c.ttsProvider());
            current.set(new Snapshot(validEndpoint, validModel,
                    ModelProvider.fromName(c.provider()), nextKey, validPrompt, c.enabled(),
                    cycle, plea, rounds, draw, autoMin, autoMax, timeout, chatTokens,
                    decisionTokens, validThinking,
                    s.tts().withApi(ttsProvider, c.ttsEndpoint(), nextTtsKey, c.ttsModel(),
                            TtsSettings.normalizeApiVoice(c.ttsApiVoice()),
                            Math.max(TtsSettings.MIN_VOLUME,
                                    Math.min(TtsSettings.MAX_VOLUME, c.ttsVolume())),
                            c.ttsEnabled()),
                    new FlowSettings(c.freezeOnRoll(), c.freezeOnThinking(), c.freezeOnPlead(),
                            c.freezeTimer(), OutputMode.fromName(c.outputMode()),
                            cn.mcai.ai.SpeechTiming.clampCps(c.revealCps())),
                    requireValidName(c.name())));
            saveLocked();
        }
    }

    /**
     * 一键把「裁决 / 聊天节奏」恢复成出厂值：间隔、开口时间、轮数、抽牌数、
     * 自主发言间隔、超时、token 上限与思考等级。接口、密钥、人设、语音设置都不动。
     */
    public Snapshot resetPace() {
        Snapshot d = Snapshot.defaults();
        synchronized (lock) {
            Snapshot s = current.get();
            Snapshot next = new Snapshot(s.endpoint(), s.model(), s.provider(), s.apiKey(),
                    s.prompt(), s.enabled(), d.cycleSeconds(), d.pleaSeconds(),
                    d.maxPleadRounds(), d.drawCount(), d.autoChatMinSeconds(),
                    d.autoChatMaxSeconds(), d.requestTimeoutSeconds(), d.maxChatTokens(),
                    d.maxDecisionTokens(), d.thinkingLevel(), s.tts(), s.flow(), s.name());
            current.set(next);
            saveLocked();
            return next;
        }
    }

    /**
     * 一键把「模型」页恢复成出厂值：接口地址、模型名、预设、思考等级、AI 开关。
     *
     * <p>密钥、人设、裁决节奏、语音设置统统不动——“恢复默认”不该顺手把 Key 清掉。</p>
     */
    public Snapshot resetModel() {
        Snapshot d = Snapshot.defaults();
        synchronized (lock) {
            Snapshot s = current.get();
            Snapshot next = new Snapshot(d.endpoint(), d.model(), d.provider(), s.apiKey(),
                    s.prompt(), d.enabled(), s.cycleSeconds(), s.pleaSeconds(),
                    s.maxPleadRounds(), s.drawCount(), s.autoChatMinSeconds(),
                    s.autoChatMaxSeconds(), s.requestTimeoutSeconds(), s.maxChatTokens(),
                    s.maxDecisionTokens(), d.thinkingLevel(), s.tts(), s.flow(), s.name());
            current.set(next);
            saveLocked();
            return next;
        }
    }

    /**
     * 一键把「语音」页恢复成出厂值：开关、接口、OpenAI 模型名/音色、音量。
     *
     * <p>保留密钥、已扫描出来的音色列表、音色目录和当前音色——那些是玩家本机的资源，
     * 重置一次就得重新扫目录，没必要。</p>
     */
    public Snapshot resetVoice() {
        TtsSettings d = TtsSettings.defaults();
        synchronized (lock) {
            Snapshot s = current.get();
            TtsSettings t = s.tts();
            TtsSettings next = new TtsSettings(d.enabled(), d.provider(), d.endpoint(),
                    t.apiKey(), d.model(), d.apiVoice(), t.refAudioPath(), t.promptText(),
                    t.promptLang(), t.textLang(), t.speed(), t.batchSize(), t.sampleSteps(),
                    t.voice(), t.voices(), d.volumePercent(), t.voiceRoot());
            Snapshot updated = s.withTts(next);
            current.set(updated);
            saveLocked();
            return updated;
        }
    }

    /**
     * 一键把「表现」页恢复成出厂值：三个冻结开关。
     *
     * <p>其它页的东西一律不动——这一页只管“世界停不停”。</p>
     */
    public Snapshot resetFlow() {
        FlowSettings d = FlowSettings.defaults();
        synchronized (lock) {
            Snapshot s = current.get();
            Snapshot next = new Snapshot(s.endpoint(), s.model(), s.provider(), s.apiKey(),
                    s.prompt(), s.enabled(), s.cycleSeconds(), s.pleaSeconds(),
                    s.maxPleadRounds(), s.drawCount(), s.autoChatMinSeconds(),
                    s.autoChatMaxSeconds(), s.requestTimeoutSeconds(), s.maxChatTokens(),
                    s.maxDecisionTokens(), s.thinkingLevel(), s.tts(), d, s.name());
            current.set(next);
            saveLocked();
            return next;
        }
    }

    /** 切换音色：写入新的参考音频、朗读文本与当前音色名。 */
    public void applyVoice(TtsVoice voice) {
        Objects.requireNonNull(voice, "voice");
        synchronized (lock) {
            Snapshot s = current.get();
            current.set(new Snapshot(s.endpoint(), s.model(), s.provider(), s.apiKey(),
                    s.prompt(), s.enabled(), s.cycleSeconds(), s.pleaSeconds(),
                    s.maxPleadRounds(), s.drawCount(), s.autoChatMinSeconds(),
                    s.autoChatMaxSeconds(), s.requestTimeoutSeconds(), s.maxChatTokens(),
                    s.maxDecisionTokens(), s.thinkingLevel(), s.tts().withVoice(voice),
                    s.flow(), s.name()));
            saveLocked();
        }
    }

    /** 只改合成参数，保留音色与参考音频。 */
    public void applyTtsTuning(double speed, int batchSize, int sampleSteps) {
        double validSpeed = Math.max(TtsSettings.MIN_SPEED,
                Math.min(TtsSettings.MAX_SPEED, speed));
        int validBatch = Math.max(TtsSettings.MIN_BATCH_SIZE,
                Math.min(TtsSettings.MAX_BATCH_SIZE, batchSize));
        int validSteps = Math.max(TtsSettings.MIN_SAMPLE_STEPS,
                Math.min(TtsSettings.MAX_SAMPLE_STEPS, sampleSteps));
        synchronized (lock) {
            Snapshot s = current.get();
            current.set(s.withTts(s.tts().withTuning(validSpeed, validBatch, validSteps)));
            saveLocked();
        }
    }

    public void updatePrompt(String prompt) {
        String valid = requireValidPrompt(prompt);
        synchronized (lock) {
            current.set(current.get().withPrompt(valid));
            saveLocked();
        }
    }

    public void updateEndpoint(String endpoint) {
        String valid = requireValidEndpoint(endpoint);
        synchronized (lock) {
            current.set(current.get().withEndpoint(valid));
            saveLocked();
        }
    }

    public void updateEnabled(boolean enabled) {
        synchronized (lock) {
            current.set(current.get().withEnabled(enabled));
            saveLocked();
        }
    }

    // 便捷读取

    public String endpoint() {
        return current.get().endpoint();
    }

    public String model() {
        return current.get().model();
    }

    public ModelProvider provider() {
        return current.get().provider();
    }

    /** 是否配置了 API Key（不回传原文）。 */
    public boolean hasApiKey() {
        return !current.get().apiKey().isBlank();
    }

    /** 当前 AI 名字；改名后广播标签、HUD、聊天记录都跟着变。 */
    public String name() {
        return current.get().name();
    }

    public String prompt() {
        return current.get().prompt();
    }

    public boolean enabled() {
        return current.get().enabled();
    }

    /** 「表现」页的三个冻结开关；旧配置没有这一节时是默认值。 */
    public FlowSettings flow() {
        return current.get().flow();
    }

    public int cycleSeconds() {
        return current.get().cycleSeconds();
    }

    public int pleaSeconds() {
        return current.get().pleaSeconds();
    }

    public int maxPleadRounds() {
        return current.get().maxPleadRounds();
    }

    public int drawCount() {
        return current.get().drawCount();
    }

    public int autoChatMinSeconds() {
        return current.get().autoChatMinSeconds();
    }

    public int autoChatMaxSeconds() {
        return current.get().autoChatMaxSeconds();
    }

    public int requestTimeoutSeconds() {
        return current.get().requestTimeoutSeconds();
    }

    public int maxChatTokens() {
        return current.get().maxChatTokens();
    }

    public int maxDecisionTokens() {
        return current.get().maxDecisionTokens();
    }

    public ThinkingLevel thinkingLevel() {
        return current.get().thinkingLevel();
    }

    public TtsSettings tts() {
        return current.get().tts();
    }

    // ------------------------------------------------------------------ JSON 映射

    /**
     * 房主的游戏名（小写）。单人存档/局域网会自动认出房主；独立服务端上没有“房主”这个概念，
     * 只能靠配置里的 {@code hostNames} 名单，界灵才知道该忌惮谁。名单为空表示不额外指定。
     */
    private static volatile java.util.Set<String> HOST_NAMES = java.util.Set.of();

    /** 配置里写明的房主名单（不可变，均为小写）。 */
    public static java.util.Set<String> hostNames() {
        return HOST_NAMES;
    }

    /** 读取 {@code hostNames: ["名字", ...]}；写错（不是字符串数组）就当没写。 */
    private static java.util.Set<String> parseHostNames(JsonElement element) {
        if (element == null || !element.isJsonArray()) {
            return java.util.Set.of();
        }
        java.util.Set<String> names = new java.util.LinkedHashSet<>();
        for (JsonElement item : element.getAsJsonArray()) {
            if (item.isJsonPrimitive()) {
                String name = item.getAsString().strip();
                if (!name.isEmpty()) {
                    names.add(name.toLowerCase(java.util.Locale.ROOT));
                }
            }
        }
        return java.util.Set.copyOf(names);
    }

    /**
     * 基础版加载旧配置时，清掉别的版本写进去的音色名、音色目录和扫描结果。
     *
     * <p>基础版不许预置任何人的音色；但玩家之前如果装过特供版，
     * 同一个 {@code mcai.json} 里会留下角色名和本机绝对路径。
     * 配置里新加了 {@code edition} 标记：不是 {@code base} 的（包括升级前没标记的老文件）
     * 都按“外来数据”处理一次，清空后立刻写回。之后玩家自己选目录、点扫描，
     * 才会重新出现音色列表。</p>
     *
     * @return 是否改动了配置（需要落盘）
     */
    private static boolean scrubForeignVoiceData(JsonElement element) {
        if (!cn.mcai.edition.EditionFlavor.hideVoiceUntilScan()
                || element == null || !element.isJsonObject()) {
            return false;
        }
        JsonObject o = element.getAsJsonObject();
        String stored = optString(o, "edition");
        if ("base".equals(stored)) {
            return false;
        }
        JsonElement ttsElement = o.get("tts");
        if (ttsElement != null && ttsElement.isJsonObject()) {
            JsonObject tts = ttsElement.getAsJsonObject();
            tts.addProperty("voice", "");
            tts.addProperty("voiceRoot", "");
            tts.addProperty("refAudioPath", "");
            tts.addProperty("promptText", TtsSettings.DEFAULT_PROMPT_TEXT);
            tts.remove("voices");
        }
        o.addProperty("edition", "base");
        LOGGER.info("基础版加载旧配置：已清空上一版遗留的音色名与音色目录，请自己选目录后重新扫描");
        return true;
    }

    private static Snapshot fromJson(JsonElement element) {
        if (element == null || !element.isJsonObject()) {
            throw new IllegalArgumentException("配置根节点不是 JSON 对象");
        }
        JsonObject o = element.getAsJsonObject();
        Snapshot d = Snapshot.defaults();
        HOST_NAMES = parseHostNames(o.get("hostNames"));

        String endpoint = sanitizeEndpoint(optString(o, "endpoint"), d.endpoint());
        String model = sanitizeModel(optString(o, "model"), d.model());
        String prompt = sanitizePrompt(optString(o, "prompt"), d.prompt());
        boolean enabled = optBoolean(o, "enabled", d.enabled());

        int cycle = clamp(optInt(o, "cycleSeconds", d.cycleSeconds()),
                MIN_CYCLE_SECONDS, MAX_CYCLE_SECONDS);
        int plea = clamp(optInt(o, "pleaSeconds", d.pleaSeconds()),
                MIN_PLEA_SECONDS, MAX_PLEA_SECONDS);
        int rounds = clamp(optInt(o, "maxPleadRounds", d.maxPleadRounds()),
                MIN_PLEAD_ROUNDS, MAX_PLEAD_ROUNDS);
        int drawCount = clamp(optInt(o, "drawCount", d.drawCount()),
                MIN_DRAW_COUNT, MAX_DRAW_COUNT);
        int autoMin = clamp(optInt(o, "autoChatMinSeconds", d.autoChatMinSeconds()),
                MIN_AUTO_CHAT_SECONDS, MAX_AUTO_CHAT_SECONDS);
        int autoMax = clamp(optInt(o, "autoChatMaxSeconds", d.autoChatMaxSeconds()),
                MIN_AUTO_CHAT_SECONDS, MAX_AUTO_CHAT_SECONDS);
        // 旧默认 120/240 秒过于安静，迁移到新的 24/48 秒（约五倍频）
        if (autoMin == 120 && autoMax == 240) {
            autoMin = 24;
            autoMax = 48;
        }
        if (autoMax < autoMin) {
            autoMax = autoMin;
        }
        int timeout = clamp(optInt(o, "requestTimeoutSeconds", d.requestTimeoutSeconds()),
                MIN_REQUEST_TIMEOUT_SECONDS, MAX_REQUEST_TIMEOUT_SECONDS);
        int chatTokens = clamp(optInt(o, "maxChatTokens", d.maxChatTokens()),
                MIN_CHAT_TOKENS, MAX_CHAT_TOKENS);
        int decisionTokens = clamp(optInt(o, "maxDecisionTokens", d.maxDecisionTokens()),
                MIN_DECISION_TOKENS, MAX_DECISION_TOKENS);
        ThinkingLevel thinking = ThinkingLevel.fromName(optString(o, "thinkingLevel"));
        ModelProvider provider = ModelProvider.fromName(optString(o, "provider"));
        String apiKey = sanitizeApiKey(optString(o, "apiKey"));
        TtsSettings tts = parseTts(o.get("tts"));

        return new Snapshot(endpoint, model, provider, apiKey, prompt, enabled, cycle, plea,
                rounds, drawCount, autoMin, autoMax, timeout, chatTokens, decisionTokens,
                thinking, tts, parseFlow(o.get("flow")),
                sanitizeName(optString(o, "name")));
    }

    /** 旧配置文件没有 {@code flow} 节点：缺什么就用默认值，不报错也不会把整份配置判成非法。 */
    private static FlowSettings parseFlow(JsonElement element) {
        return FlowSettings.fromJson(element);
    }

    private static TtsSettings parseTts(JsonElement element) {
        TtsSettings d = TtsSettings.defaults();
        if (element == null || !element.isJsonObject()) {
            return d;
        }
        JsonObject t = element.getAsJsonObject();
        double speed = d.speed();
        JsonElement speedElement = t.get("speed");
        if (speedElement != null && speedElement.isJsonPrimitive()) {
            try {
                speed = speedElement.getAsDouble();
            } catch (RuntimeException ignored) {
                speed = d.speed();
            }
        }
        String endpoint = optString(t, "endpoint");
        String refAudio = optString(t, "refAudioPath");
        String promptText = optString(t, "promptText");
        String promptLang = optString(t, "promptLang");
        String textLang = optString(t, "textLang");
        int batchSize = optInt(t, "batchSize", d.batchSize());
        int sampleSteps = optInt(t, "sampleSteps", d.sampleSteps());
        return new TtsSettings(
                optBoolean(t, "enabled", d.enabled()),
                TtsProvider.fromName(optString(t, "provider")),
                endpoint == null ? d.endpoint() : endpoint,
                sanitizeApiKey(optString(t, "apiKey")),
                optString(t, "model") == null ? d.model() : optString(t, "model"),
                TtsSettings.normalizeApiVoice(optString(t, "apiVoice")),
                refAudio == null ? d.refAudioPath() : refAudio,
                promptText == null ? d.promptText() : promptText,
                promptLang == null ? d.promptLang() : promptLang,
                textLang == null ? d.textLang() : textLang,
                speed,
                batchSize,
                sampleSteps,
                optString(t, "voice"),
                parseVoices(t.get("voices")),
                clamp(optInt(t, "volume", d.volumePercent()),
                        TtsSettings.MIN_VOLUME, TtsSettings.MAX_VOLUME),
                optString(t, "voiceRoot") == null ? d.voiceRoot() : optString(t, "voiceRoot")
        );
    }

    private static List<TtsVoice> parseVoices(JsonElement element) {
        if (element == null || !element.isJsonArray()) {
            return List.of();
        }
        List<TtsVoice> voices = new java.util.ArrayList<>();
        for (JsonElement entry : element.getAsJsonArray()) {
            if (!entry.isJsonObject()) {
                continue;
            }
            JsonObject o = entry.getAsJsonObject();
            TtsVoice voice = new TtsVoice(
                    optString(o, "name"),
                    optString(o, "gptWeights"),
                    optString(o, "sovitsWeights"),
                    optString(o, "refAudioPath"),
                    optString(o, "promptText"));
            if (voice.usable()) {
                voices.add(voice);
            }
            if (voices.size() >= TtsSettings.MAX_VOICES) {
                break;
            }
        }
        return voices;
    }

    private static JsonObject toVoiceJson(TtsVoice voice) {
        JsonObject o = new JsonObject();
        o.addProperty("name", voice.name());
        o.addProperty("gptWeights", voice.gptWeights());
        o.addProperty("sovitsWeights", voice.sovitsWeights());
        o.addProperty("refAudioPath", voice.refAudioPath());
        o.addProperty("promptText", voice.promptText());
        return o;
    }

    private static JsonObject toJson(Snapshot s) {
        JsonObject o = new JsonObject();
        // 版本标记：换版时才知道哪些音色数据是别的版本留下的
        o.addProperty("edition", cn.mcai.edition.EditionFlavor.ID);
        o.addProperty("endpoint", s.endpoint());
        o.addProperty("model", s.model());
        o.addProperty("provider", s.provider().name());
        o.addProperty("apiKey", s.apiKey());
        o.addProperty("prompt", s.prompt());
        o.addProperty("name", s.name());
        o.addProperty("enabled", s.enabled());
        o.addProperty("cycleSeconds", s.cycleSeconds());
        o.addProperty("pleaSeconds", s.pleaSeconds());
        o.addProperty("maxPleadRounds", s.maxPleadRounds());
        o.addProperty("drawCount", s.drawCount());
        o.addProperty("autoChatMinSeconds", s.autoChatMinSeconds());
        o.addProperty("autoChatMaxSeconds", s.autoChatMaxSeconds());
        o.addProperty("requestTimeoutSeconds", s.requestTimeoutSeconds());
        o.addProperty("maxChatTokens", s.maxChatTokens());
        o.addProperty("maxDecisionTokens", s.maxDecisionTokens());
        o.addProperty("thinkingLevel", s.thinkingLevel().name());
        o.add("flow", s.flow().toJson());
        if (!HOST_NAMES.isEmpty()) {
            com.google.gson.JsonArray hosts = new com.google.gson.JsonArray();
            for (String name : HOST_NAMES) {
                hosts.add(name);
            }
            o.add("hostNames", hosts);
        }
        JsonObject tts = new JsonObject();
        tts.addProperty("enabled", s.tts().enabled());
        tts.addProperty("provider", s.tts().provider().name());
        tts.addProperty("endpoint", s.tts().endpoint());
        tts.addProperty("apiKey", s.tts().apiKey());
        tts.addProperty("model", s.tts().model());
        tts.addProperty("apiVoice", s.tts().apiVoice());
        tts.addProperty("refAudioPath", s.tts().refAudioPath());
        tts.addProperty("promptText", s.tts().promptText());
        tts.addProperty("promptLang", s.tts().promptLang());
        tts.addProperty("textLang", s.tts().textLang());
        tts.addProperty("speed", s.tts().speed());
        tts.addProperty("batchSize", s.tts().batchSize());
        tts.addProperty("sampleSteps", s.tts().sampleSteps());
        tts.addProperty("voice", s.tts().activeVoiceName());
        tts.addProperty("voiceRoot", s.tts().voiceRoot());
        tts.addProperty("volume", s.tts().volumePercent());
        com.google.gson.JsonArray voiceArray = new com.google.gson.JsonArray();
        for (TtsVoice voice : s.tts().voices()) {
            voiceArray.add(toVoiceJson(voice));
        }
        tts.add("voices", voiceArray);
        o.add("tts", tts);
        return o;
    }

    // ------------------------------------------------------------------ 校验

    /** 严格校验一份快照，非法时抛出 {@link IllegalArgumentException}。 */
    public static void validate(Snapshot s) {
        Objects.requireNonNull(s, "snapshot");
        requireValidEndpoint(s.endpoint());
        requireValidModel(s.model());
        requireValidPrompt(s.prompt());
        requireInRange("cycleSeconds", s.cycleSeconds(), MIN_CYCLE_SECONDS, MAX_CYCLE_SECONDS);
        requireInRange("pleaSeconds", s.pleaSeconds(), MIN_PLEA_SECONDS, MAX_PLEA_SECONDS);
        requireInRange("maxPleadRounds", s.maxPleadRounds(), MIN_PLEAD_ROUNDS, MAX_PLEAD_ROUNDS);
        requireInRange("autoChatMinSeconds", s.autoChatMinSeconds(),
                MIN_AUTO_CHAT_SECONDS, MAX_AUTO_CHAT_SECONDS);
        requireInRange("autoChatMaxSeconds", s.autoChatMaxSeconds(),
                MIN_AUTO_CHAT_SECONDS, MAX_AUTO_CHAT_SECONDS);
        if (s.autoChatMaxSeconds() < s.autoChatMinSeconds()) {
            throw new IllegalArgumentException("autoChatMaxSeconds 不能小于 autoChatMinSeconds");
        }
        requireInRange("requestTimeoutSeconds", s.requestTimeoutSeconds(),
                MIN_REQUEST_TIMEOUT_SECONDS, MAX_REQUEST_TIMEOUT_SECONDS);
        requireInRange("maxChatTokens", s.maxChatTokens(), MIN_CHAT_TOKENS, MAX_CHAT_TOKENS);
        requireInRange("maxDecisionTokens", s.maxDecisionTokens(),
                MIN_DECISION_TOKENS, MAX_DECISION_TOKENS);
        if (s.thinkingLevel() == null) {
            throw new IllegalArgumentException("thinkingLevel 不能为空");
        }
        if (s.provider() == null) {
            throw new IllegalArgumentException("provider 不能为空");
        }
        if (s.apiKey().length() > MAX_API_KEY_LENGTH) {
            throw new IllegalArgumentException("apiKey 长度不能超过 " + MAX_API_KEY_LENGTH);
        }
        requireInRange("drawCount", s.drawCount(), MIN_DRAW_COUNT, MAX_DRAW_COUNT);
        if (s.tts() == null) {
            throw new IllegalArgumentException("tts 不能为空");
        }
        if (s.tts().batchSize() < TtsSettings.MIN_BATCH_SIZE
                || s.tts().batchSize() > TtsSettings.MAX_BATCH_SIZE) {
            throw new IllegalArgumentException("tts.batchSize 必须在 "
                    + TtsSettings.MIN_BATCH_SIZE + ".." + TtsSettings.MAX_BATCH_SIZE + " 之间");
        }
        if (s.tts().sampleSteps() < TtsSettings.MIN_SAMPLE_STEPS
                || s.tts().sampleSteps() > TtsSettings.MAX_SAMPLE_STEPS) {
            throw new IllegalArgumentException("tts.sampleSteps 必须在 "
                    + TtsSettings.MIN_SAMPLE_STEPS + ".." + TtsSettings.MAX_SAMPLE_STEPS + " 之间");
        }
        if (s.tts().speed() < TtsSettings.MIN_SPEED || s.tts().speed() > TtsSettings.MAX_SPEED) {
            throw new IllegalArgumentException("tts.speed 必须在 "
                    + TtsSettings.MIN_SPEED + ".." + TtsSettings.MAX_SPEED + " 之间");
        }
        if (s.tts().enabled()) {
            requireValidEndpoint(s.tts().endpoint());
            if (s.tts().provider() == TtsProvider.GPT_SOVITS && s.tts().refAudioPath().isBlank()) {
                throw new IllegalArgumentException("GPT-SoVITS 启用时必须填写参考音频路径");
            }
        }
    }

    /** 校验并规范化 endpoint：必须为 http(s)、有主机名，去掉末尾斜杠。 */
    public static String requireValidEndpoint(String raw) {
        if (raw == null) {
            throw new IllegalArgumentException("endpoint 不能为空");
        }
        String value = raw.trim();
        if (value.isEmpty()) {
            throw new IllegalArgumentException("endpoint 不能为空");
        }
        if (value.length() > MAX_ENDPOINT_LENGTH) {
            throw new IllegalArgumentException("endpoint 长度不能超过 " + MAX_ENDPOINT_LENGTH);
        }
        if (value.chars().anyMatch(Character::isWhitespace)) {
            throw new IllegalArgumentException("endpoint 不能包含空白字符");
        }
        URI uri;
        try {
            uri = new URI(value);
        } catch (URISyntaxException e) {
            throw new IllegalArgumentException("endpoint 不是合法的 URI", e);
        }
        String scheme = uri.getScheme();
        if (scheme == null) {
            throw new IllegalArgumentException("endpoint 必须以 http:// 或 https:// 开头");
        }
        String lower = scheme.toLowerCase(Locale.ROOT);
        if (!lower.equals("http") && !lower.equals("https")) {
            throw new IllegalArgumentException("endpoint 必须以 http:// 或 https:// 开头");
        }
        if (uri.getHost() == null || uri.getHost().isBlank()) {
            throw new IllegalArgumentException("endpoint 缺少主机名");
        }
        while (value.length() > 1 && value.endsWith("/")) {
            value = value.substring(0, value.length() - 1);
        }
        return value;
    }

    public static String requireValidPrompt(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("prompt 不能为空");
        }
        String value = raw.strip();
        if (value.length() > MAX_PROMPT_LENGTH) {
            throw new IllegalArgumentException("prompt 长度不能超过 " + MAX_PROMPT_LENGTH);
        }
        return value;
    }

    public static String requireValidModel(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("model 不能为空");
        }
        String value = raw.trim();
        if (value.length() > MAX_MODEL_LENGTH) {
            throw new IllegalArgumentException("model 长度不能超过 " + MAX_MODEL_LENGTH);
        }
        return value;
    }

    private static void requireInRange(String name, int value, int min, int max) {
        if (value < min || value > max) {
            throw new IllegalArgumentException(name + " 必须在 " + min + ".." + max + " 之间，实际为 " + value);
        }
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static String sanitizeEndpoint(String raw, String fallback) {
        try {
            return requireValidEndpoint(raw);
        } catch (IllegalArgumentException e) {
            LOGGER.warn("配置 endpoint 非法（{}），回退默认值", e.getMessage());
            return fallback;
        }
    }

    /** 名字只能是单行短文本：去掉控制字符与方括号，长度 1–16。 */
    public static String sanitizeName(String raw) {
        if (raw == null) {
            return DEFAULT_NAME;
        }
        String name = raw.replaceAll("[\\p{Cntrl}【】\\[\\]]", "").strip();
        if (name.isBlank()) {
            return DEFAULT_NAME;
        }
        return name.length() <= MAX_NAME_LENGTH ? name : name.substring(0, MAX_NAME_LENGTH);
    }

    private static String requireValidName(String raw) {
        String name = sanitizeName(raw);
        if (name.isBlank()) {
            throw new IllegalArgumentException("名字不能为空");
        }
        return name;
    }

    private static String sanitizeApiKey(String raw) {
        if (raw == null) {
            return "";
        }
        String key = raw.replace("\n", "").replace("\r", "").strip();
        return key.length() <= MAX_API_KEY_LENGTH ? key : "";
    }

    private static String sanitizeModel(String raw, String fallback) {
        try {
            return requireValidModel(raw);
        } catch (IllegalArgumentException e) {
            LOGGER.warn("配置 model 非法（{}），回退默认值", e.getMessage());
            return fallback;
        }
    }

    private static String sanitizePrompt(String raw, String fallback) {
        try {
            return requireValidPrompt(raw);
        } catch (IllegalArgumentException e) {
            LOGGER.warn("配置 prompt 非法（{}），回退默认人设", e.getMessage());
            return fallback;
        }
    }

    private static String optString(JsonObject o, String key) {
        JsonElement e = o.get(key);
        if (e == null || e.isJsonNull() || !e.isJsonPrimitive()) {
            return null;
        }
        return e.getAsString();
    }

    private static int optInt(JsonObject o, String key, int fallback) {
        JsonElement e = o.get(key);
        if (e == null || !e.isJsonPrimitive()) {
            return fallback;
        }
        try {
            return e.getAsInt();
        } catch (RuntimeException ex) {
            return fallback;
        }
    }

    private static boolean optBoolean(JsonObject o, String key, boolean fallback) {
        JsonElement e = o.get(key);
        if (e == null || !e.isJsonPrimitive()) {
            return fallback;
        }
        try {
            return e.getAsBoolean();
        } catch (RuntimeException ex) {
            return fallback;
        }
    }

    private static final class Holder {
        private static final McAiConfig INSTANCE = loadDefault();

        private static McAiConfig loadDefault() {
            McAiConfig config = new McAiConfig();
            config.load();
            return config;
        }
    }

    /** 不可变配置快照。 */
    public record Snapshot(
            String endpoint,
            String model,
            ModelProvider provider,
            String apiKey,
            String prompt,
            boolean enabled,
            int cycleSeconds,
            int pleaSeconds,
            int maxPleadRounds,
            int drawCount,
            int autoChatMinSeconds,
            int autoChatMaxSeconds,
            int requestTimeoutSeconds,
            int maxChatTokens,
            int maxDecisionTokens,
            ThinkingLevel thinkingLevel,
            TtsSettings tts,
            FlowSettings flow,
            String name
    ) {

        public Snapshot {
            Objects.requireNonNull(endpoint, "endpoint");
            Objects.requireNonNull(model, "model");
            Objects.requireNonNull(provider, "provider");
            Objects.requireNonNull(prompt, "prompt");
            Objects.requireNonNull(thinkingLevel, "thinkingLevel");
            Objects.requireNonNull(tts, "tts");
            Objects.requireNonNull(flow, "flow");
            apiKey = apiKey == null ? "" : apiKey.strip();
            name = (name == null || name.isBlank()) ? DEFAULT_NAME : name.strip();
        }

        public static Snapshot defaults() {
            return new Snapshot(
                    DEFAULT_ENDPOINT,
                    DEFAULT_MODEL,
                    ModelProvider.LOCAL,
                    "",
                    DEFAULT_PROMPT.strip(),
                    true,
                    300,
                    30,
                    1,
                    5, // 默认摊开 5 张，可在面板改 3–7
                    24,
                    48,
                    45,
                    220,
                    180,
                    ThinkingLevel.MEDIUM,
                    TtsSettings.defaults(),
                    FlowSettings.defaults(),
                    DEFAULT_NAME
            );
        }

        public Snapshot withPrompt(String newPrompt) {
            return new Snapshot(endpoint, model, provider, apiKey, newPrompt, enabled,
                    cycleSeconds, pleaSeconds, maxPleadRounds, drawCount,
                    autoChatMinSeconds, autoChatMaxSeconds, requestTimeoutSeconds,
                    maxChatTokens, maxDecisionTokens, thinkingLevel, tts, flow, name);
        }

        public Snapshot withEndpoint(String newEndpoint) {
            return new Snapshot(newEndpoint, model, provider, apiKey, prompt, enabled,
                    cycleSeconds, pleaSeconds, maxPleadRounds, drawCount,
                    autoChatMinSeconds, autoChatMaxSeconds, requestTimeoutSeconds,
                    maxChatTokens, maxDecisionTokens, thinkingLevel, tts, flow, name);
        }

        public Snapshot withTts(TtsSettings newTts) {
            return new Snapshot(endpoint, model, provider, apiKey, prompt, enabled,
                    cycleSeconds, pleaSeconds, maxPleadRounds, drawCount,
                    autoChatMinSeconds, autoChatMaxSeconds, requestTimeoutSeconds,
                    maxChatTokens, maxDecisionTokens, thinkingLevel, newTts, flow, name);
        }

        public Snapshot withEnabled(boolean newEnabled) {
            return new Snapshot(endpoint, model, provider, apiKey, prompt, newEnabled,
                    cycleSeconds, pleaSeconds, maxPleadRounds, drawCount,
                    autoChatMinSeconds, autoChatMaxSeconds, requestTimeoutSeconds,
                    maxChatTokens, maxDecisionTokens, thinkingLevel, tts, flow, name);
        }

        /** 面板保存时用：数字项已由调用方夹进合法区间。 */
        public Snapshot withEditable(EditableConfig c, TtsSettings newTts) {
            return new Snapshot(c.endpoint(), c.model(), ModelProvider.fromName(c.provider()),
                    c.apiKey(), c.prompt(), c.enabled(), c.cycleSeconds(), c.pleaSeconds(),
                    c.maxPleadRounds(), c.drawCount(), c.autoChatMinSeconds(),
                    c.autoChatMaxSeconds(), c.requestTimeoutSeconds(), c.maxChatTokens(),
                    c.maxDecisionTokens(), thinkingLevel, newTts,
                    new FlowSettings(c.freezeOnRoll(), c.freezeOnThinking(), c.freezeOnPlead(),
                            c.freezeTimer(), OutputMode.fromName(c.outputMode()),
                            cn.mcai.ai.SpeechTiming.clampCps(c.revealCps())),
                    c.name());
        }
    }
}
