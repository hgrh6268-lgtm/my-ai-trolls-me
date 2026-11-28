package cn.mcai.client;

import cn.mcai.platform.ClientNet;
import cn.mcai.ai.ThinkingLevel;
import cn.mcai.config.EditableConfig;
import cn.mcai.config.McAiConfig;
import cn.mcai.config.ModelProvider;
import cn.mcai.config.OutputMode;
import cn.mcai.config.PersonaPresets;
import cn.mcai.config.TtsProvider;
import cn.mcai.config.TtsSettings;
import cn.mcai.network.ConfigSyncPayload;
import cn.mcai.network.ConfigUpdatePayload;
import cn.mcai.network.TestRequestPayload;
import cn.mcai.network.TriggerEventPayload;
import cn.mcai.network.PersonaAdminPayload;
import cn.mcai.network.PersonaListPayload;
import cn.mcai.network.ResetDefaultsPayload;
import cn.mcai.network.TtsTestPayload;
import cn.mcai.network.VoiceScanPayload;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 按 O 打开的控制面板，分四页：模型 / 裁决 / 语音 / 人物设定。
 *
 * <p>布局按窗口高度自适应：每页的输入行数固定，行高在 15–26 之间取，
 * 输入框左侧永远有常驻标签（之前只写 hint，填了值标签就消失，只剩一串数字）。</p>
 *
 * <p>裁决页的标签带单位，鼠标移到任意一项上，顶部说明行会解释这一项具体控制什么。</p>
 */
public class AiConfigScreen extends Screen {
    private static final int GAP = 8;

    /** 人物预设缓存：服务端推一次，之后开面板直接可用。 */
    private static volatile List<PresetView> personas = List.of();

    private record PresetView(String name, String prompt, boolean builtin) {
    }

    private final boolean canEdit;
    private List<String> voiceNames;
    private boolean hasApiKey;
    private boolean hasTtsApiKey;
    private int page;

    /** 人物页“出厂人设”要点两次：第一次只提示，第二次才换掉编辑框内容。 */
    private boolean confirmPersonaReset;

    private String endpoint;
    private String model;
    private ModelProvider provider;
    private String prompt;
    private boolean enabled;
    private boolean ttsEnabled;
    private ThinkingLevel thinking;
    private String voice;
    private String cycleText;
    private String pleaText;
    private String roundsText;
    private String drawText;
    private String autoMinText;
    private String autoMaxText;
    private String timeoutText;
    private String chatTokensText;
    private String decisionTokensText;
    private String apiKeyInput = "";
    private String ttsEndpoint;
    private TtsProvider ttsProvider;
    private String ttsModel;
    private String ttsApiVoice;
    private String ttsApiKeyInput = "";
    private int ttsVolume = TtsSettings.DEFAULT_VOLUME;
    /** 「表现」页：摊牌 / 思考 / 求情三段要不要停世界。 */
    private boolean freezeOnRoll;
    private boolean freezeOnThinking;
    private boolean freezeOnPlead;
    /** 冻结时在屏幕上方显示倒计时。 */
    private boolean freezeTimer = true;
    /** 台词显示方式与匀速字速（0.12.0）。 */
    private OutputMode outputMode = OutputMode.OFF;
    private String cpsText = "12";
    /** 面板里“音色目录”输入框的内容；只在这里存，点扫描才提交。 */
    private String voiceRootInput = "";
    private String aiName = McAiConfig.DEFAULT_NAME;
    private String presetName = "";
    private String activePreset = "";

    private String status = "";

    private int contentX;
    private int contentWidth;
    private int contentTop;
    private int rowH;
    private int fieldH = 18;
    private int btnH = 20;
    private int tabH = 20;
    private int bottomY;
    private Button testButton;

    /** 人物设定页的控件引用：换预设只原地刷新，不重建界面（重建会丢输入框焦点）。 */
    private CycleField<String> personaButton;
    private MultiLineEditBox promptBox;
    private EditBox presetNameBox;
    private Button deletePersonaButton;
    /** 预设列表一次开面板只问一次；以前每次 init 都问，回来的推送又触发重建，来回死循环。 */
    private boolean personasRequested;

    /** 每行的标签与说明；同时用来判断鼠标悬停。 */
    private final List<Field> fields = new ArrayList<>();

    private record Field(String label, int x, int y, int w, int h, String explain) {
        boolean contains(double mx, double my) {
            return mx >= x && mx <= x + w && my >= y && my <= y + h;
        }
    }

    public AiConfigScreen(ConfigSyncPayload sync) {
        super(Component.literal(titleOf(sync)));
        this.canEdit = sync.canEdit();
        this.readSync(sync);
    }

    /**
     * 把服务端推来的配置读进面板字段。
     *
     * <p>构造时调用；面板已经开着时也走这里（见 {@link #applySync}），
     * 这样“恢复默认”之后不会整屏重开、把玩家正在看的页签切回第一页。</p>
     */
    private void readSync(ConfigSyncPayload sync) {
        EditableConfig c;
        try {
            c = McAiConfig.parseEditable(sync.json());
        } catch (RuntimeException e) {
            c = new EditableConfig("http://127.0.0.1:8080/v1", "qwen3.5-9b-abliterated", "LOCAL",
                    "", "你是界灵。", true, "MEDIUM", false, "", 300, 30, 1, 5, 24, 48, 45,
                    220, 180, "http://127.0.0.1:9880", "GPT_SOVITS", "", "tts-1", "alloy", 85,
                    false, false, true, true, "OFF", 12, McAiConfig.DEFAULT_NAME);
        }
        this.voiceNames = sync.voiceNames() == null ? List.of() : sync.voiceNames();
        this.hasApiKey = sync.hasApiKey();
        this.hasTtsApiKey = sync.hasTtsApiKey();
        this.endpoint = c.endpoint();
        this.model = c.model();
        this.provider = ModelProvider.fromName(c.provider());
        this.prompt = c.prompt();
        this.enabled = c.enabled();
        this.thinking = ThinkingLevel.fromName(c.thinkingLevel());
        this.ttsEnabled = c.ttsEnabled();
        this.voice = c.voice() == null ? "" : c.voice();
        this.cycleText = Integer.toString(c.cycleSeconds());
        this.pleaText = Integer.toString(c.pleaSeconds());
        this.roundsText = Integer.toString(c.maxPleadRounds());
        this.drawText = Integer.toString(c.drawCount());
        this.autoMinText = Integer.toString(c.autoChatMinSeconds());
        this.autoMaxText = Integer.toString(c.autoChatMaxSeconds());
        this.timeoutText = Integer.toString(c.requestTimeoutSeconds());
        this.chatTokensText = Integer.toString(c.maxChatTokens());
        this.decisionTokensText = Integer.toString(c.maxDecisionTokens());
        this.ttsEndpoint = c.ttsEndpoint() == null ? "" : c.ttsEndpoint();
        this.ttsProvider = TtsProvider.fromName(c.ttsProvider());
        this.ttsModel = c.ttsModel() == null ? "" : c.ttsModel();
        this.ttsApiVoice = c.ttsApiVoice() == null ? "" : c.ttsApiVoice();
        this.ttsVolume = Math.max(0, Math.min(100, c.ttsVolume()));
        this.freezeOnRoll = c.freezeOnRoll();
        this.freezeOnThinking = c.freezeOnThinking();
        this.freezeOnPlead = c.freezeOnPlead();
        this.freezeTimer = c.freezeTimer();
        this.outputMode = OutputMode.fromName(c.outputMode());
        this.cpsText = Integer.toString(cn.mcai.ai.SpeechTiming.clampCps(c.revealCps()));
        this.aiName = McAiConfig.sanitizeName(c.name());
        this.voiceRootInput = readVoiceRoot(sync.json());
        if (sync.message() != null && !sync.message().isBlank()) {
            // 扫描目录、恢复默认之类的操作结果，服务端随配置一起回传
            this.status = sync.message();
        }
    }

    /**
     * 服务端回推了新配置（扫描音色目录、恢复默认、别的管理员改了设置）。
     *
     * <p>面板开着就原地刷值并重建控件，保留当前页签；关着才新开一屏。</p>
     */
    public void applySync(ConfigSyncPayload sync) {
        this.readSync(sync);
        this.rebuildWidgets();
    }

    /** 从同步过来的配置 JSON 里取 {@code tts.voiceRoot}（面板只读，不参与保存）。 */
    private static String readVoiceRoot(String json) {
        try {
            JsonObject root = JsonParser.parseString(json).getAsJsonObject();
            JsonElement tts = root.get("tts");
            if (tts != null && tts.isJsonObject() && tts.getAsJsonObject().has("voiceRoot")) {
                return tts.getAsJsonObject().get("voiceRoot").getAsString();
            }
        } catch (RuntimeException ignored) {
            // 解析失败就当没设置
        }
        return "";
    }

    /** 标题里带上当前名字，改名后“什么控制面板”也跟着变。 */
    private static String titleOf(ConfigSyncPayload sync) {
        String name = McAiConfig.DEFAULT_NAME;
        try {
            name = McAiConfig.sanitizeName(McAiConfig.parseEditable(sync.json()).name());
        } catch (RuntimeException ignored) {
            name = McAiConfig.DEFAULT_NAME;
        }
        return sync.canEdit() ? name + " · 控制面板" : name + " · 控制面板（只读）";
    }

    /**
     * 服务端推来人物预设时调用。
     *
     * <p>这里只原地换掉下拉里的候选值，<b>不重建界面</b>。以前是
     * {@code rebuildWidgets()}，而 {@code init()} 又会重新发一次 list 请求，
     * 于是“请求 → 推送 → 重建 → 再请求”无限循环：画面里每帧都在重建按钮，
     * 刚切走的预设项立刻被重建回上一次套用的那项，看起来就是“只能往右切、切不回来”。</p>
     */
    public static void acceptPersonas(PersonaListPayload payload) {
        List<PresetView> parsed = new java.util.ArrayList<>();
        try {
            JsonArray array = JsonParser.parseString(payload.json()).getAsJsonArray();
            for (JsonElement element : array) {
                JsonObject o = element.getAsJsonObject();
                parsed.add(new PresetView(
                        o.has("name") ? o.get("name").getAsString() : "",
                        o.has("prompt") ? o.get("prompt").getAsString() : "",
                        o.has("builtin") && o.get("builtin").getAsBoolean()));
            }
        } catch (RuntimeException ignored) {
            // 解析失败就保留旧缓存
        }
        personas = List.copyOf(parsed);
        if (net.minecraft.client.Minecraft.getInstance().screen
                instanceof AiConfigScreen screen) {
            screen.refreshPersonaChoices();
            // 保存/删除的结果由服务端回传，直接盖在面板状态行上
            if (payload.message() != null && !payload.message().isBlank()) {
                screen.status = payload.message();
            }
        }
    }

    @Override
    protected void init() {
        this.fields.clear();
        this.contentWidth = Math.min(560, Math.max(230, this.width - 20));
        this.contentX = Math.max(6, (this.width - this.contentWidth) / 2);
        boolean compact = this.height < 210;
        this.contentTop = compact ? 46 : 58;
        this.bottomY = this.height - 24;
        int rows = rowsOnPage(this.page);
        int available = Math.max(60, this.bottomY - 22 - this.contentTop);
        this.rowH = Math.max(15, Math.min(26, available / rows));
        if (this.page == 3) {
            // 人物页底部要留“建议 + 状态 + 测试结果”三行（36px）加一个至少 30px 的编辑框，
            // 行高先让一让，否则编辑框会压到状态行上（正文和“已套用预设…”叠在一起）。
            int spare = this.bottomY - 22 - this.contentTop - 66;
            if (spare > 0) {
                this.rowH = Math.max(15, Math.min(this.rowH, spare / 2));
            }
        }
        this.fieldH = Math.max(13, Math.min(18, this.rowH - 2));
        this.btnH = Math.max(14, Math.min(20, this.rowH - 2));
        this.tabH = Math.max(16, Math.min(20, this.rowH - 1));

        int tabW = Math.min(112, (this.contentWidth - GAP * 4) / 5);
        int tabTotal = tabW * 5 + GAP * 4;
        int tabX = (this.width - tabTotal) / 2;
        // 窄窗口里每个标签只有 47px 左右，四字标签会被挤掉，换成两字
        boolean shortTabs = tabW < 60;
        addTab(tabX, tabW, 0, "模型");
        addTab(tabX + (tabW + GAP), tabW, 1, "裁决");
        addTab(tabX + (tabW + GAP) * 2, tabW, 2, "语音");
        addTab(tabX + (tabW + GAP) * 3, tabW, 3, shortTabs ? "人物" : "人物设定");
        addTab(tabX + (tabW + GAP) * 4, tabW, 4, "表现");

        switch (this.page) {
            case 0 -> initModelPage();
            case 1 -> initPacePage();
            case 2 -> initVoicePage();
            case 3 -> initPromptPage();
            default -> initFlowPage();
        }
        initBottom();
    }

    private int rowsOnPage(int pageIndex) {
        return switch (pageIndex) {
            case 1 -> 5;
            // 接口 / 地址 / (目录 或 模型名) / 音色 / 音量 / Key
            // 基础版没扫出音色前不画“音色”那一行，行数也要跟着少一行
            case 2 -> this.showVoiceRow() ? 6 : 5;
            case 3 -> 2;
            // 三个冻结开关 + 两个快捷按钮 + 倒计时 + 输出方式 (+ 字速)
            // 跟随模型流式时字速不参与（模型自己决定快慢），那一行不画，行数少一行
            case 4 -> this.outputMode == OutputMode.STREAM ? 5 : 6;
            default -> 5;
        };
    }

    /**
     * 基础版不预置任何音色：玩家没填目录、没点扫描之前，界面上不该出现“音色”选择。
     * 特供版保持原样（它有本机默认音色）。
     */
    private boolean showVoiceRow() {
        return this.ttsProvider == TtsProvider.GPT_SOVITS
                && (!cn.mcai.edition.EditionFlavor.hideVoiceUntilScan()
                    || !this.voiceNames.isEmpty());
    }

    private void addTab(int x, int width, int pageIndex, String label) {
        boolean current = this.page == pageIndex;
        Button tab = Button.builder(Component.literal((current ? "◆ " : "") + label),
                        button -> {
                            if (this.page != pageIndex) {
                                this.page = pageIndex;
                                this.confirmPersonaReset = false;
                                this.rebuildWidgets();
                            }
                        })
                .bounds(x, 26, width, this.tabH)
                .build();
        this.addRenderableWidget(tab);
    }

    // ---------------------------------------------------------------- 模型页

    private void initModelPage() {
        int half = columnWidth(2);
        List<ModelProvider> providers = List.of(ModelProvider.values());
        CycleField<ModelProvider> providerButton = CycleField.create(this.contentX, rowY(0), half,
                this.btnH, providers, providers.indexOf(this.provider),
                p -> Component.literal("预设：" + p.label()), null,
                value -> this.provider = value);
        providerButton.active = this.canEdit;
        this.addRenderableWidget(providerButton);

        Button presetButton = Button.builder(Component.literal("填入预设地址"), button -> {
            String e = this.provider.defaultEndpoint();
            String m = this.provider.defaultModel();
            if (!e.isBlank()) {
                this.endpoint = e;
            }
            if (!m.isBlank()) {
                this.model = m;
            }
            this.status = "已填入 " + this.provider.label() + " 的地址与模型名，可继续手改";
            this.rebuildWidgets();
        }).bounds(this.contentX + half + GAP, rowY(0), half, this.btnH).build();
        presetButton.active = this.canEdit;
        this.addRenderableWidget(presetButton);

        textField(1, "接口地址", this.endpoint, this.contentWidth,
                "OpenAI 兼容的 /v1 地址，例如 https://api.deepseek.com/v1",
                "请求发到哪台机器/哪家服务。本地 llama.cpp 一般是 http://127.0.0.1:8080/v1。",
                value -> this.endpoint = value);

        textField(2, "模型名", this.model, this.contentWidth,
                "例如 qwen3.5-9b-abliterated、deepseek-chat、gpt-4o-mini",
                "服务端要求填的模型标识，写错会直接 400。",
                value -> this.model = value);

        List<ThinkingLevel> levels = List.of(ThinkingLevel.values());
        CycleField<ThinkingLevel> thinkingButton = CycleField.create(this.contentX, rowY(3), half,
                this.btnH, levels, levels.indexOf(this.thinking),
                level -> Component.literal("思考：" + level.label()), null,
                value -> this.thinking = value);
        thinkingButton.active = this.canEdit;
        this.addRenderableWidget(thinkingButton);

        CycleButton<Boolean> enabledButton = CycleButton.booleanBuilder(
                        Component.literal("AI：开启"), Component.literal("AI：关闭"))
                .withInitialValue(this.enabled)
                .create(this.contentX + half + GAP, rowY(3), half, this.btnH,
                        Component.literal("AI 功能"), (button, value) -> this.enabled = value);
        enabledButton.active = this.canEdit;
        this.addRenderableWidget(enabledButton);

        textField(4, "API Key", this.apiKeyInput, this.contentWidth,
                this.hasApiKey ? "已配置；留空保持原 Key，填 - 清除"
                        : "云端接口需要（DeepSeek / OpenAI）；本地服务可留空",
                "只存本地 config/mcai.json，请求带 Bearer；不同步给别人，也不写日志。",
                value -> this.apiKeyInput = value);
    }

    // ---------------------------------------------------------------- 裁决页

    private void initPacePage() {
        numberField(0, 0, "抽牌间隔(秒)", this.cycleText,
                "每隔多少秒自动抽一次牌（30–86400）。想立刻来一轮用 /mcai now。",
                value -> this.cycleText = value);
        numberField(0, 1, "开口时间(秒)", this.pleaText,
                "放话之后留给你们说话的时间（10–120 秒）。这段时间 AI 只回话不动手；"
                        + "世界停不停看「表现」页的“求情冻结”，倒计时从台词真正显示时开始。",
                value -> this.pleaText = value);

        numberField(1, 0, "求情轮数", this.roundsText,
                "放话后让玩家求情的轮数：0 = 放完话直接裁决，1 = 一轮，最多 3 轮。",
                value -> this.roundsText = value);
        numberField(1, 1, "抽牌数(张)", this.drawText,
                "每次摊开几张命运牌（3–7）。AI 只能从这几张里挑一张执行。",
                value -> this.drawText = value);

        numberField(2, 0, "发言最短(秒)", this.autoMinText,
                "没人说话时，AI 主动开口的最短间隔（秒）。",
                value -> this.autoMinText = value);
        numberField(2, 1, "发言最长(秒)", this.autoMaxText,
                "AI 主动开口的最长间隔（秒）。到点也没新事情，它会沉默，不硬挤一句。",
                value -> this.autoMaxText = value);

        numberField(3, 0, "请求超时(秒)", this.timeoutText,
                "单次模型请求最多等多久（5–300 秒）。云端模型慢就调大。",
                value -> this.timeoutText = value);
        numberField(3, 1, "聊天上限", this.chatTokensText,
                "聊天回复最多生成多少 token，太小会说到一半被截断。",
                value -> this.chatTokensText = value);

        numberField(4, 0, "裁决上限", this.decisionTokensText,
                "裁决决策最多生成多少 token，太小会返回不完整的 JSON。",
                value -> this.decisionTokensText = value);
        // “恢复默认”统一放到底部那一排，四页都有；这里不再单独摆一个
    }

    // ---------------------------------------------------------------- 表现页

    /**
     * 「表现」页：世界在三个阶段里停不停。
     *
     * <p>以前整轮一冻到底，最难受的是思考那 5–15 秒只能原地干等；抽卡那一段
     * 玩家本来就卡在抽卡界面里，冻不冻只影响世界跑不跑。所以拆成三个开关。</p>
     */
    private void initFlowPage() {
        int half = columnWidth(2);
        freezeToggle(0, 0, "摊牌时冻结",
                "抽卡动画那几秒世界停不停。人在抽卡界面里本来就动不了，"
                        + "这一项只决定怪会不会趁机靠近。",
                this.freezeOnRoll, value -> this.freezeOnRoll = value);
        freezeToggle(0, 1, "思考时冻结",
                "AI 推演那 5–15 秒世界停不停。关掉就能同时干点别的——"
                        + "代价是怪会动、会掉饥饿，站着不动也可能被打。",
                this.freezeOnThinking, value -> this.freezeOnThinking = value);
        freezeToggle(1, 0, "求情时冻结",
                "开口倒计时那几十秒世界停不停。关掉的话玩家能跑远、挖方块甚至反杀，"
                        + "裁决的“仪式感”会散掉。",
                this.freezeOnPlead, value -> this.freezeOnPlead = value);

        Button allFrozen = Button.builder(Component.literal("全部冻结（老行为）"), button -> {
            this.freezeOnRoll = true;
            this.freezeOnThinking = true;
            this.freezeOnPlead = true;
            this.status = "已改成整轮冻结；点“保存并关闭”才生效";
            this.rebuildWidgets();
        }).bounds(this.contentX + half + GAP, rowY(1), half, this.btnH).build();
        allFrozen.active = this.canEdit;
        this.addRenderableWidget(allFrozen);
        this.fields.add(new Field("", this.contentX + half + GAP, rowY(1), half, this.btnH,
                "一键回到 0.11.2 的行为：摊牌、思考、求情全都停世界。"));

        Button allRunning = Button.builder(Component.literal("世界全不停"), button -> {
            this.freezeOnRoll = false;
            this.freezeOnThinking = false;
            this.freezeOnPlead = false;
            this.status = "已改成三段都不停世界；点“保存并关闭”才生效";
            this.rebuildWidgets();
        }).bounds(this.contentX, rowY(2), half, this.btnH).build();
        allRunning.active = this.canEdit;
        this.addRenderableWidget(allRunning);
        this.fields.add(new Field("", this.contentX, rowY(2), half, this.btnH,
                "三段全程世界照常运转：怪会动、会掉饥饿，只有 AI 的话和结算面板会打断你。"));

        List<OutputMode> modes = List.of(OutputMode.values());
        CycleField<OutputMode> modeButton = CycleField.create(this.contentX, rowY(4),
                this.contentWidth, this.btnH, modes, modes.indexOf(this.outputMode),
                mode -> Component.literal("输出方式：" + mode.label()), null,
                value -> {
                    boolean hadCps = this.outputMode != OutputMode.STREAM;
                    this.outputMode = value;
                    // 切到/切离“跟随模型流式”时，下面的字速行要跟着出现/消失
                    if (hadCps != (value != OutputMode.STREAM)) {
                        this.rebuildWidgets();
                    }
                });
        modeButton.active = this.canEdit;
        this.addRenderableWidget(modeButton);
        this.fields.add(new Field("", this.contentX, rowY(4), this.contentWidth, this.btnH,
                "跟随模型流式＝模型吐一个字，屏幕上出一个字，不等语音（最像“它正在说话”，"
                        + "但声音会晚半秒到两秒）；等语音后匀速＝先合成好语音，再按声音长度逐字铺开，"
                        + "字和声音同步；直接显示＝整句一次蹦出来（老行为）。"
                        + "流式/匀速时，聊天栏那一行都要等屏幕上铺完才出现。"));

        if (this.outputMode != OutputMode.STREAM) {
            // 这一行只对“等语音后匀速”有意义：没语音就当固定字速用，有语音就按音频时长走
            numberField(5, 0, "匀速字/秒", this.cpsText,
                    "“等语音后匀速”用：没有语音时每秒铺几个字（4–40，默认 12）；"
                            + "有语音时按音频时长走，这个值不生效。",
                    value -> this.cpsText = value);
        }

        freezeToggle(3, 0, "冻结倒计时",
                "冻结时在屏幕上方显示还要停多久（求情阶段是倒计时，AI 思考阶段显示已经停了多久）。"
                        + "只影响你自己的显示，不改变世界停不停。",
                this.freezeTimer, value -> this.freezeTimer = value);
    }

    private void freezeToggle(int row, int column, String label, String explain,
                              boolean value, java.util.function.Consumer<Boolean> setter) {
        int columnW = columnWidth(2);
        int x = this.contentX + column * (columnW + GAP);
        CycleButton<Boolean> button = CycleButton.booleanBuilder(
                        Component.literal(label + "：开"), Component.literal(label + "：关"))
                .withInitialValue(value)
                .create(x, rowY(row), columnW, this.btnH, Component.literal(label),
                        (widget, newValue) -> setter.accept(newValue));
        button.active = this.canEdit;
        this.addRenderableWidget(button);
        this.fields.add(new Field("", x, rowY(row), columnW, this.btnH, explain));
    }

    // ---------------------------------------------------------------- 语音页

    private void initVoicePage() {
        int half = columnWidth(2);
        List<TtsProvider> providers = List.of(TtsProvider.values());
        CycleField<TtsProvider> providerButton = CycleField.create(this.contentX, rowY(0), half,
                this.btnH, providers, providers.indexOf(this.ttsProvider),
                p -> Component.literal("语音：" + p.label()), null,
                value -> {
                    this.ttsProvider = value;
                    // 换接口要换掉“音色”那一行的控件类型（下拉 / 输入框），这一页只能重建。
                    this.rebuildWidgets();
                });
        providerButton.active = this.canEdit;
        this.addRenderableWidget(providerButton);

        CycleButton<Boolean> enabledButton = CycleButton.booleanBuilder(
                        Component.literal("TTS：开启"), Component.literal("TTS：关闭"))
                .withInitialValue(this.ttsEnabled)
                .create(this.contentX + half + GAP, rowY(0), half, this.btnH,
                        Component.literal("TTS 语音"), (button, value) -> this.ttsEnabled = value);
        enabledButton.active = this.canEdit;
        this.addRenderableWidget(enabledButton);

        int row = 1;
        textField(row++, "接口地址", this.ttsEndpoint, this.contentWidth,
                "SoVITS 填 http://127.0.0.1:9880；OpenAI 填 https://api.openai.com/v1",
                "语音服务地址。SoVITS 走 api_v2.py，OpenAI 兼容走 /v1/audio/speech。",
                value -> this.ttsEndpoint = value);

        if (this.ttsProvider == TtsProvider.GPT_SOVITS) {
            // 音色目录：用户自己填，点“扫描”才去读这个文件夹（不猜任何默认路径）
            int scanW = 56;
            textFieldAt(this.contentX, rowY(row), this.contentWidth - scanW - 4,
                    "音色目录", this.voiceRootInput,
                    this.voiceRootInput.isBlank() ? "点这里填你自己的音色文件夹" : "扫描这个文件夹",
                    "填 GPT-SoVITS 的模型总目录（每个角色一个子文件夹，里面有 .ckpt、.pth 和参考音频），"
                            + "点“扫描”才会读取；不填就不扫任何目录。",
                    value -> this.voiceRootInput = value);
            Button scanButton = Button.builder(Component.literal("扫描"),
                            button -> this.scanVoiceRoot())
                    .bounds(this.contentX + this.contentWidth - scanW, rowY(row), scanW, this.btnH)
                    .build();
            scanButton.active = this.canEdit;
            this.addRenderableWidget(scanButton);
            row++;

            if (showVoiceRow()) {
                List<String> choices = this.voiceNames;
                CycleField<String> voiceButton = CycleField.create(this.contentX, rowY(row),
                        this.contentWidth, this.btnH, choices, choices.indexOf(this.voice),
                        name -> Component.literal("音色：" + name),
                        // 特供版扫不到音色时如实提示（基础版那种情况整行都不画）
                        Component.literal(this.voiceNames.isEmpty()
                                ? "音色：未扫描（先填目录再点扫描）" : "音色：" + this.voice),
                        value -> this.voice = value);
                voiceButton.active = this.canEdit && !choices.isEmpty();
                this.addRenderableWidget(voiceButton);
                // 这里以前漏了 row++：音色下拉和下面的音量滑条落在同一行，
                // 两串文字直接叠在一起（“音量：75%（和游戏…”看着像糊了）。
                row++;
            }
            // 基础版没扫描结果时整行不画：不显示任何预置音色，也不给“未扫描”的假选项。
        } else {
            textField(row++, "模型名", this.ttsModel, this.contentWidth,
                    "OpenAI 语音模型，例如 tts-1",
                    "OpenAI 兼容接口的模型名。",
                    value -> this.ttsModel = value);
            textField(row++, "音色", this.ttsApiVoice, this.contentWidth,
                    "OpenAI 音色，例如 alloy / echo / nova",
                    "OpenAI 兼容接口的音色名，直接透传给对方。",
                    value -> this.ttsApiVoice = value);
        }

        int volumeRow = row++;
        VolumeSlider slider = new VolumeSlider(this.contentX, rowY(volumeRow), this.contentWidth,
                this.btnH, this.ttsVolume, value -> this.ttsVolume = value);
        slider.active = this.canEdit;
        this.addRenderableWidget(slider);
        this.fields.add(new Field("", this.contentX, rowY(volumeRow), this.contentWidth, this.btnH,
                "面板音量 0–100%；最终音量 = 面板音量 × 游戏里“语音”滑块的音量。"));

        textFieldAt(this.contentX, rowY(row), this.contentWidth - 58, "API Key",
                this.ttsApiKeyInput,
                this.hasTtsApiKey ? "已配置；留空保持，填 - 清除" : "OpenAI 需要；本地服务可留空",
                "云端语音服务的密钥，和聊天模型的 Key 分开存。",
                value -> this.ttsApiKeyInput = value);

        Button tryButton = Button.builder(Component.literal("试听"),
                        button -> this.testVoice())
                .bounds(this.contentX + this.contentWidth - 54, rowY(row), 54, this.btnH)
                .build();
        tryButton.active = this.canEdit;
        this.addRenderableWidget(tryButton);
    }

    private void initPromptPage() {
        if (!this.personasRequested) {
            this.personasRequested = true;
            ClientNet.send(new PersonaAdminPayload("list", "", ""));
        }

        int half = columnWidth(2);
        textFieldAt(this.contentX, rowY(0), half, "名字", this.aiName,
                "叫得顺口就行，2–16 字",
                "改名后聊天标签、HUD、面板标题都会跟着变；人设正文里的“界灵”也会被替换。",
                value -> this.aiName = value);

        // 预设：左右都能翻，第一项之前的“自定义”状态用 noneLabel 表示，不再塞占位项。
        List<String> choices = new ArrayList<>();
        for (PresetView preset : personas) {
            choices.add(preset.name());
        }
        this.matchActivePreset();
        this.personaButton = CycleField.create(this.contentX + half + GAP, rowY(0), half,
                this.btnH, choices, choices.indexOf(this.activePreset),
                name -> Component.literal("预设：" + name),
                Component.literal("预设：自定义"),
                this::applyPreset);
        this.personaButton.active = this.canEdit && !choices.isEmpty();
        this.addRenderableWidget(this.personaButton);
        // 只为了悬停说明，不画标题（label 传空串）
        this.fields.add(new Field("", this.contentX + half + GAP, rowY(0), half, this.btnH,
                "左键下一项、右键上一项、滚轮也能翻；套用后要点“保存并关闭”才真正生效。"));

        // 窄窗口（如 270 宽）三个按钮各占 50 会把“预设名”挤没，缩到 44
        int buttonW = this.contentWidth < 320 ? 44 : 50;
        int nameFieldW = this.contentWidth - (buttonW + GAP) * 3;
        this.presetNameBox = textFieldAt(this.contentX, rowY(1), nameFieldW, "预设名",
                this.presetName,
                "给这套人设起个名字",
                "留空点“另存为”会自动起名；官方预设的名字不能占用。",
                value -> this.presetName = value);

        Button newPreset = Button.builder(Component.literal("新建"), b -> this.newPreset())
                .bounds(this.contentX + nameFieldW + GAP, rowY(1), buttonW, this.btnH).build();
        newPreset.active = this.canEdit;
        this.addRenderableWidget(newPreset);

        Button savePreset = Button.builder(Component.literal("另存为"), b -> this.savePreset())
                .bounds(this.contentX + nameFieldW + GAP * 2 + buttonW, rowY(1), buttonW,
                        this.btnH).build();
        savePreset.active = this.canEdit;
        this.addRenderableWidget(savePreset);

        this.deletePersonaButton = Button.builder(Component.literal("删除"), b -> this.deletePreset())
                .bounds(this.contentX + nameFieldW + GAP * 3 + buttonW * 2, rowY(1), buttonW,
                        this.btnH).build();
        this.deletePersonaButton.active = this.canEdit && this.deletable();
        this.addRenderableWidget(this.deletePersonaButton);

        // 底部三行（建议 / 状态 / 测试结果）要占 36px，编辑框在它们上面收住
        int top = this.contentTop + this.rowH * 2 + 6;
        int height = Math.max(30, this.bottomY - 36 - top);
        this.promptBox = new MultiLineEditBox(
                this.font, this.contentX, top, this.contentWidth, height,
                Component.literal("这里是 AI 的人物设定：身份、性格、说话风格、底线"),
                Component.literal("人物设定")
        );
        this.promptBox.setCharacterLimit(6000);
        this.promptBox.setValue(this.prompt);
        this.promptBox.setValueListener(value -> this.prompt = value);
        this.promptBox.active = this.canEdit;
        this.addRenderableWidget(this.promptBox);
    }

    /** 预设列表有变化时原地同步，不重建界面。 */
    private void refreshPersonaChoices() {
        if (this.page != 3 || this.personaButton == null) {
            return;
        }
        List<String> choices = new ArrayList<>();
        for (PresetView preset : personas) {
            choices.add(preset.name());
        }
        this.matchActivePreset();
        this.personaButton.setValues(choices, choices.indexOf(this.activePreset));
        this.personaButton.active = this.canEdit && !choices.isEmpty();
        if (this.deletePersonaButton != null) {
            this.deletePersonaButton.active = this.canEdit && this.deletable();
        }
    }

    /** 人设正文和某个预设完全一样，就把它认成当前预设，免得下拉永远显示“自定义”。 */
    private void matchActivePreset() {
        String current = this.prompt == null ? "" : this.prompt.strip();
        for (PresetView preset : personas) {
            if (preset.name().equals(this.activePreset)) {
                return;
            }
        }
        for (PresetView preset : personas) {
            if (PersonaPresets.applyName(preset.prompt(), this.aiName).strip().equals(current)) {
                this.activePreset = preset.name();
                if (this.presetName == null || this.presetName.isBlank()) {
                    this.setPresetName(preset.name());
                }
                return;
            }
        }
        this.activePreset = "";
    }

    private void applyPreset(String name) {
        if (!this.canEdit || name == null) {
            return;
        }
        for (PresetView preset : personas) {
            if (preset.name().equals(name)) {
                this.prompt = PersonaPresets.applyName(preset.prompt(), this.aiName);
                this.setPresetName(preset.name());
                this.activePreset = preset.name();
                if (this.promptBox != null) {
                    this.promptBox.setValue(this.prompt);
                }
                if (this.deletePersonaButton != null) {
                    this.deletePersonaButton.active = this.canEdit && this.deletable();
                }
                this.status = "已套用预设「" + preset.name() + "」，记得点保存";
                return;
            }
        }
    }

    private boolean builtinSelected() {
        for (PresetView preset : personas) {
            if (preset.name().equals(this.activePreset)) {
                return preset.builtin();
            }
        }
        return true;
    }

    /** 只有选中了“自己存下来的那一个”才允许删。 */
    private boolean deletable() {
        return this.activePreset != null && !this.activePreset.isBlank() && !builtinSelected();
    }

    /**
     * 另存为：名字留空就自动起一个不重名的（“我的预设 N”），
     * 名字和官方预设撞了就直接在面板里说清楚——以前这种情况只有聊天栏一条消息，
     * 面板挡着看不见，玩家以为按钮没反应。
     */
    private void savePreset() {
        if (!this.canEdit) {
            return;
        }
        String name = this.presetName == null ? "" : this.presetName.strip();
        if (name.isEmpty()) {
            name = this.nextUntitled();
            this.setPresetName(name);
        }
        for (PresetView preset : personas) {
            if (preset.builtin() && preset.name().equalsIgnoreCase(name)) {
                this.status = "「" + preset.name() + "」是官方预设，不能覆盖；点“新建”换个名字再存";
                return;
            }
        }
        if (this.prompt == null || this.prompt.isBlank()) {
            this.status = "人物设定是空的，没什么可存";
            return;
        }
        ClientNet.send(new PersonaAdminPayload("save", name, this.prompt));
        this.activePreset = name;
        this.status = "正在保存预设「" + name + "」…";
    }

    /** 新建：只清空“名字”和选中状态，正文留着——改完点另存为就是一个新预设，不会误删手写内容。 */
    private void newPreset() {
        if (!this.canEdit) {
            return;
        }
        this.setPresetName("");
        this.activePreset = "";
        if (this.personaButton != null) {
            this.personaButton.setSelectedIndex(-1);
        }
        if (this.deletePersonaButton != null) {
            this.deletePersonaButton.active = false;
        }
        this.status = "已清空名字与预设选择；写好人设后点“另存为”就是新预设";
    }

    /** 名字同时写进字段和输入框，避免“框里显示 A、实际存的是 B”。 */
    private void setPresetName(String name) {
        this.presetName = name == null ? "" : name;
        if (this.presetNameBox != null) {
            this.presetNameBox.setValue(this.presetName);
        }
    }

    /** 找一个没被占用的默认名字。 */
    private String nextUntitled() {
        for (int i = 1; i < 100; i++) {
            String candidate = "我的预设 " + i;
            boolean taken = false;
            for (PresetView preset : personas) {
                if (preset.name().equalsIgnoreCase(candidate)) {
                    taken = true;
                    break;
                }
            }
            if (!taken) {
                return candidate;
            }
        }
        return "我的预设 " + System.currentTimeMillis() % 1000;
    }

    private void deletePreset() {
        if (!this.canEdit) {
            return;
        }
        if (!this.deletable()) {
            this.status = "官方预设不能删除；自己存的预设要先在预设里选中它";
            return;
        }
        ClientNet.send(new PersonaAdminPayload("delete", this.activePreset, ""));
        this.status = "正在删除预设「" + this.activePreset + "」…";
        this.activePreset = "";
        if (this.personaButton != null) {
            this.personaButton.setSelectedIndex(-1);
        }
        if (this.deletePersonaButton != null) {
            this.deletePersonaButton.active = false;
        }
    }

    private void initBottom() {
        // 原来只有四个按钮，且“恢复默认参数”只长在裁决页。现在固定五格，
        // 第四格跟着当前页走：模型/裁决/语音 = 恢复本页默认，人物页 = 出厂人设。
        boolean narrow = this.contentWidth < 300;
        int buttonW = (this.contentWidth - GAP * 4) / 5;
        this.testButton = Button.builder(
                        Component.literal(narrow ? "测试" : "测试连接"), button -> this.runTest())
                .bounds(this.contentX, this.bottomY, buttonW, this.btnH)
                .build();
        this.testButton.active = this.canEdit && !ClientTestState.pending();
        this.addRenderableWidget(this.testButton);

        Button triggerButton = Button.builder(
                        Component.literal(narrow ? "裁决" : "立即裁决"),
                        button -> this.triggerEvent())
                .bounds(this.contentX + (buttonW + GAP), this.bottomY, buttonW, this.btnH)
                .build();
        triggerButton.active = this.canEdit;
        this.addRenderableWidget(triggerButton);

        Button libraryButton = Button.builder(Component.literal("指令库"),
                        button -> this.openLibrary())
                .bounds(this.contentX + (buttonW + GAP) * 2, this.bottomY, buttonW, this.btnH)
                .build();
        this.addRenderableWidget(libraryButton);

        int resetX = this.contentX + (buttonW + GAP) * 3;
        Button resetButton = Button.builder(Component.literal(this.resetLabel(narrow)),
                        button -> this.resetPage())
                .bounds(resetX, this.bottomY, buttonW, this.btnH)
                .build();
        resetButton.active = this.canEdit;
        this.addRenderableWidget(resetButton);
        this.fields.add(new Field("", resetX, this.bottomY, buttonW, this.btnH, this.resetHint()));

        Button saveButton = Button.builder(
                        Component.literal(narrow ? "保存" : "保存并关闭"), button -> this.save())
                .bounds(this.contentX + (buttonW + GAP) * 4, this.bottomY, buttonW, this.btnH)
                .build();
        saveButton.active = this.canEdit;
        this.addRenderableWidget(saveButton);
    }

    private String resetLabel(boolean narrow) {
        return switch (this.page) {
            case 3 -> narrow ? "默认人设" : "出厂人设";
            default -> narrow ? "默认" : "恢复默认";
        };
    }

    private String resetHint() {
        return switch (this.page) {
            case 0 -> "恢复模型页默认：接口地址、模型名、预设、思考等级、AI 开关；Key 与人设保留。";
            case 1 -> "恢复裁决页默认：抽牌间隔、开口时间、轮数、抽牌数、发言间隔、超时与 token 上限。";
            case 2 -> "恢复语音页默认：语音开关、接口、模型名/音色、音量；密钥与已扫描的音色保留。";
            case 4 -> "恢复表现页默认：摊牌不冻结、思考不冻结、求情冻结（世界只在开口时间里停）。";
            default -> "把编辑框换回出厂人设（名字保留）；点两次才生效，且要点“保存并关闭”才真正写入。";
        };
    }

    /** 底部第四格：参数页把这一页恢复出厂；人物页换成出厂人设（两次确认）。 */
    private void resetPage() {
        if (!this.canEdit) {
            return;
        }
        if (this.page == 3) {
            this.resetPersonaPrompt();
            return;
        }
        String section = switch (this.page) {
            case 0 -> ResetDefaultsPayload.MODEL;
            case 2 -> ResetDefaultsPayload.VOICE;
            case 4 -> ResetDefaultsPayload.FLOW;
            default -> ResetDefaultsPayload.PACE;
        };
        this.confirmPersonaReset = false;
        ClientNet.send(new ResetDefaultsPayload(section));
        this.status = "已请求恢复本页默认参数…";
    }

    /** 出厂人设：第一次点只警告，再点一次才替换编辑框内容（不点保存不会落盘）。 */
    private void resetPersonaPrompt() {
        if (!this.confirmPersonaReset) {
            this.confirmPersonaReset = true;
            this.status = "再点一次“出厂人设”就会把编辑框换成出厂人设（未保存前不会写进配置）";
            return;
        }
        String name = McAiConfig.sanitizeName(this.aiName);
        this.prompt = McAiConfig.DEFAULT_PROMPT.replace("界灵", name);
        if (this.promptBox != null) {
            this.promptBox.setValue(this.prompt);
        }
        this.confirmPersonaReset = false;
        this.status = "已填入出厂人设；确认无误后点“保存并关闭”";
    }

    // ---------------------------------------------------------------- 行布局

    private int rowY(int row) {
        return this.contentTop + row * this.rowH;
    }

    private int columnWidth(int columns) {
        return (this.contentWidth - GAP * (columns - 1)) / columns;
    }

    private void textField(int row, String label, String value, int width, String hint,
                           String explain, java.util.function.Consumer<String> setter) {
        textFieldAt(this.contentX, rowY(row), width, label, value, hint, explain, setter);
    }

    private EditBox textFieldAt(int x, int y, int width, String label, String value, String hint,
                                String explain, java.util.function.Consumer<String> setter) {
        int labelW = labelWidth(width);
        this.fields.add(new Field(fitLabel(label, labelW), x, y, width, this.fieldH, explain));
        int boxX = x + labelW + 4;
        int boxW = width - labelW - 4;
        EditBox box = new EditBox(this.font, boxX, y, boxW, this.fieldH, Component.literal(label));
        box.setMaxLength(200);
        box.setValue(value == null ? "" : value);
        box.setHint(Component.literal(hint));
        box.setResponder(setter);
        box.setEditable(this.canEdit);
        this.addRenderableWidget(box);
        return box;
    }

    private void numberField(int row, int column, String label, String value, String explain,
                             java.util.function.Consumer<String> setter) {
        int columnW = columnWidth(2);
        int x = this.contentX + column * (columnW + GAP);
        int labelW = labelWidth(columnW);
        this.fields.add(new Field(fitLabel(label, labelW), x, rowY(row), columnW, this.fieldH,
                explain));
        int boxX = x + labelW + 4;
        int boxW = columnW - labelW - 4;
        EditBox box = new EditBox(this.font, boxX, rowY(row), boxW, this.fieldH,
                Component.literal(label));
        box.setMaxLength(8);
        box.setValue(value == null ? "" : value);
        box.setHint(Component.literal("0"));
        box.setResponder(setter);
        box.setEditable(this.canEdit);
        this.addRenderableWidget(box);
    }

    /** 标签宽度：够放“抽牌间隔(秒)”这种写法，又不挤掉输入框。 */
    private int labelWidth(int columnW) {
        return Math.min(66, Math.max(36, (int) (columnW / 2.45)));
    }

    /** 窄窗口放不下“(秒)”时先去掉单位，再不行才截字；完整说明仍在悬停里。 */
    private String fitLabel(String label, int labelW) {
        String text = label == null ? "" : label;
        if (this.font.width(text) > labelW) {
            int open = text.indexOf('(');
            if (open > 0) {
                text = text.substring(0, open);
            }
        }
        while (text.length() > 1 && this.font.width(text) > labelW) {
            text = text.substring(0, text.length() - 1);
        }
        return text;
    }

    // ---------------------------------------------------------------- 行为

    private void runTest() {
        if (!this.canEdit) {
            return;
        }
        ClientTestState.begin();
        ClientNet.send(new TestRequestPayload(this.endpoint, this.model,
                this.thinking.ordinal(), this.apiKeyInput));
    }

    /** 扫描玩家填的音色目录：只把这个路径交给服务端，服务端扫完回推新配置。 */
    private void scanVoiceRoot() {
        if (!this.canEdit) {
            return;
        }
        String path = this.voiceRootInput == null ? "" : this.voiceRootInput.strip();
        if (path.isEmpty()) {
            this.status = "先在“音色目录”里填一个文件夹路径，再点扫描";
            return;
        }
        ClientNet.send(new VoiceScanPayload(path));
        this.status = "正在扫描 " + path + " …";
    }

    private void testVoice() {
        if (!this.canEdit) {
            return;
        }
        ClientNet.send(TtsTestPayload.INSTANCE);
    }

    private void openLibrary() {
        ClientNet.send(
                new cn.mcai.network.ActionAdminPayload("list", "", "", false));
        this.minecraft.setScreen(new ActionLibraryScreen(this, this.canEdit,
                McAiConfig.sanitizeName(this.aiName)));
    }

    private void triggerEvent() {
        if (!this.canEdit) {
            return;
        }
        ClientNet.send(TriggerEventPayload.INSTANCE);
        this.onClose();
    }

    private void save() {
        if (!this.canEdit) {
            return;
        }
        int cycle = parseInt(this.cycleText, 30, 86_400, 300);
        int plea = parseInt(this.pleaText, 10, 120, 30);
        int rounds = parseInt(this.roundsText, 0, 3, 1);
        int draw = parseInt(this.drawText, 3, 7, 5);
        int autoMin = parseInt(this.autoMinText, 10, 18_000, 24);
        int autoMax = parseInt(this.autoMaxText, 10, 18_000, 48);
        int timeout = parseInt(this.timeoutText, 5, 300, 45);
        int chatTokens = parseInt(this.chatTokensText, 32, 1024, 220);
        int decisionTokens = parseInt(this.decisionTokensText, 32, 1024, 180);
        if (this.endpoint.isBlank() || this.model.isBlank()) {
            this.status = "接口地址和模型名不能为空";
            return;
        }
        if (cycle < 0 || plea < 0 || rounds < 0 || draw < 0 || autoMin < 0 || autoMax < 0
                || timeout < 0 || chatTokens < 0 || decisionTokens < 0) {
            this.status = "数字填错了：请填写范围内的整数";
            return;
        }
        if (autoMax < autoMin) {
            this.status = "自主发言的最长间隔不能小于最短间隔";
            return;
        }
        JsonObject o = new JsonObject();
        o.addProperty("endpoint", this.endpoint.strip());
        o.addProperty("model", this.model.strip());
        o.addProperty("provider", this.provider.name());
        o.addProperty("apiKey", this.apiKeyInput == null ? "" : this.apiKeyInput.strip());
        o.addProperty("prompt", this.prompt);
        o.addProperty("name", McAiConfig.sanitizeName(this.aiName));
        o.addProperty("enabled", this.enabled);
        o.addProperty("thinkingLevel", this.thinking.name());
        o.addProperty("ttsEnabled", this.ttsEnabled);
        o.addProperty("voice", this.voice);
        o.addProperty("cycleSeconds", cycle);
        o.addProperty("pleaSeconds", plea);
        o.addProperty("maxPleadRounds", rounds);
        o.addProperty("drawCount", draw);
        o.addProperty("autoChatMinSeconds", autoMin);
        o.addProperty("autoChatMaxSeconds", autoMax);
        o.addProperty("requestTimeoutSeconds", timeout);
        o.addProperty("maxChatTokens", chatTokens);
        o.addProperty("maxDecisionTokens", decisionTokens);
        o.addProperty("ttsEndpoint", this.ttsEndpoint);
        o.addProperty("ttsProvider", this.ttsProvider.name());
        o.addProperty("ttsApiKey", this.ttsApiKeyInput == null ? "" : this.ttsApiKeyInput.strip());
        o.addProperty("ttsModel", this.ttsModel);
        o.addProperty("ttsApiVoice", this.ttsApiVoice);
        o.addProperty("ttsVolume", this.ttsVolume);
        o.addProperty("freezeOnRoll", this.freezeOnRoll);
        o.addProperty("freezeOnThinking", this.freezeOnThinking);
        o.addProperty("freezeOnPlead", this.freezeOnPlead);
        o.addProperty("freezeTimer", this.freezeTimer);
        o.addProperty("outputMode", this.outputMode.name());
        o.addProperty("revealCps", cn.mcai.ai.SpeechTiming.clampCps(
                parseInt(this.cpsText, cn.mcai.ai.SpeechTiming.MIN_CPS,
                        cn.mcai.ai.SpeechTiming.MAX_CPS, cn.mcai.ai.SpeechTiming.DEFAULT_CPS)));
        ClientNet.send(new ConfigUpdatePayload(o.toString()));
        this.onClose();
    }

    /** 解析失败返回 -1，交给 save() 提示；合法时夹到区间内。 */
    private int parseInt(String raw, int min, int max, int fallback) {
        try {
            int value = Integer.parseInt(raw == null ? "" : raw.strip());
            return Math.max(min, Math.min(max, value));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    // ---------------------------------------------------------------- 渲染

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        if (this.testButton != null) {
            this.testButton.active = this.canEdit && !ClientTestState.pending();
        }

        graphics.drawCenteredString(this.font, this.title, this.width / 2, 8, 0xFFEDF2FA);

        // 顶部说明行：默认提示，悬停某一行时换成那一行的完整解释
        Field hovered = null;
        for (Field field : this.fields) {
            if (field.contains(mouseX, mouseY)) {
                hovered = field;
                break;
            }
        }
        if (this.contentTop - 10 > 26 + this.tabH) {
            String hint = hovered == null ? pageHint() : hovered.explain();
            graphics.drawString(this.font, fit(hint, this.contentWidth), this.contentX,
                    this.contentTop - 10, hovered == null ? 0xFF8FA0B5 : 0xFFE6C86B);
        }

        for (Field field : this.fields) {
            graphics.drawString(this.font, field.label(), field.x(),
                    field.y() + (this.fieldH - 8) / 2,
                    field == hovered ? 0xFFF2D98B : 0xFFB9C7D8);
        }

        if (this.page == 3) {
            graphics.drawString(this.font,
                    "人设越具体，说话越稳；建议写清身份、脾气、说话长度和底线。",
                    this.contentX, this.bottomY - 34, 0xFF8FA0B5);
        }
        if (!this.status.isBlank()) {
            graphics.drawString(this.font, fit(this.status, this.contentWidth),
                    this.contentX, this.bottomY - 23, 0xFFFFD166);
        }
        this.renderTestResult(graphics, this.bottomY - 12);
        if (!this.canEdit) {
            String note = "只读：只有管理员能改设置或测试接口。";
            graphics.drawString(this.font, note,
                    this.contentX + this.contentWidth - this.font.width(note), 48, 0xFFFFA0A0);
        }
        if (hovered != null) {
            graphics.renderTooltip(this.font, Component.literal(hovered.explain()),
                    mouseX, mouseY);
        }
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(graphics, mouseX, mouseY, partialTick);
        // 半透明底衬画在原版渐变之上、控件之下
        graphics.fill(this.contentX - 8, 4, this.contentX + this.contentWidth + 8,
                this.height - 4, 0xA00B0D12);
        graphics.fill(this.contentX - 8, 4, this.contentX + this.contentWidth + 8, 5, 0xFF3C4A5E);
    }

    private String pageHint() {
        return switch (this.page) {
            case 0 -> "选一个预设可自动填地址；Key 只存本地，不会同步给别人。";
            case 1 -> "把鼠标移到任一项上，这里会解释它什么时候生效、单位是什么。";
            case 4 -> "世界停不停按阶段分开设；这三项只影响世界是否运转，不改变你能不能动。";
            case 2 -> this.ttsProvider == TtsProvider.GPT_SOVITS
                    ? "音色目录由你自己填：点“扫描”才会读那个文件夹，不填就不扫。"
                    : "语音接口与音量；面板音量会和游戏里的“语音”滑块相乘。";
            default -> "预设：左键下一项、右键上一项；改完记得点保存。{name} 会换成当前名字。";
        };
    }

    private String fit(String text, int maxWidth) {
        if (this.font.width(text) <= maxWidth) {
            return text;
        }
        String trimmed = text;
        while (trimmed.length() > 2 && this.font.width(trimmed + "…") > maxWidth) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed + "…";
    }

    private void renderTestResult(GuiGraphics graphics, int y) {
        if (ClientTestState.pending()) {
            graphics.drawString(this.font, "测试中…正在向接口发送一次极短请求",
                    this.contentX, y, 0xFFC792EA);
            return;
        }
        if (!ClientTestState.hasResult()) {
            return;
        }
        String text = ClientTestState.message();
        String prefix = ClientTestState.ok() ? "✓ " : "✗ ";
        String suffix = ClientTestState.ok() && ClientTestState.latencyMs() > 0
                ? "（" + ClientTestState.latencyMs() + " ms）" : "";
        String line = ClientAiStatus.trim(prefix + text + suffix, 78);
        graphics.drawString(this.font, line, this.contentX, y,
                ClientTestState.ok() ? 0xFF7BD88F : 0xFFFF8A80);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** 音量滑条：0–100%，改动即时写进 ttsVolume，保存时提交。 */
    private static final class VolumeSlider extends AbstractSliderButton {
        private final java.util.function.IntConsumer onChange;

        VolumeSlider(int x, int y, int width, int height, int percent,
                     java.util.function.IntConsumer onChange) {
            super(x, y, width, height, Component.literal("音量：" + percent + "%"),
                    Math.max(0, Math.min(100, percent)) / 100.0);
            this.onChange = onChange;
            updateMessage();
        }

        @Override
        protected void updateMessage() {
            // 只留百分比：长句在窄窗口里会跟隔壁控件挤在一起，解释放到悬停说明里
            setMessage(Component.literal("音量：" + Math.round(this.value * 100) + "%"));
        }

        @Override
        protected void applyValue() {
            this.onChange.accept((int) Math.round(this.value * 100));
        }
    }
}
