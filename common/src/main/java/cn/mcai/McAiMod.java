package cn.mcai;

import cn.mcai.action.ActionDefinition;
import cn.mcai.action.ActionLibrary;
import cn.mcai.action.GameActionExecutor;
import cn.mcai.ai.AiClient;
import cn.mcai.ai.ThinkingLevel;
import cn.mcai.config.McAiConfig;
import cn.mcai.config.TtsProvider;
import cn.mcai.config.TtsSettings;
import cn.mcai.config.TtsVoice;
import cn.mcai.config.VoiceLibrary;
import cn.mcai.event.GameEventLog;
import cn.mcai.item.ForgetRitual;
import cn.mcai.item.ForgetStun;
import cn.mcai.item.McItems;
import cn.mcai.item.RecoverRitual;
import cn.mcai.item.RefreshState;
import cn.mcai.session.PlayerTags;
import cn.mcai.config.PersonaPresets;
import cn.mcai.network.ActionAdminPayload;
import cn.mcai.network.ActionListPayload;
import cn.mcai.network.ConfigRequestPayload;
import cn.mcai.network.PersonaAdminPayload;
import cn.mcai.network.PersonaListPayload;
import cn.mcai.network.ResetDefaultsPayload;
import cn.mcai.network.SpeechPayload;
import cn.mcai.network.SpeechStreamPayload;
import cn.mcai.network.ConfigSyncPayload;
import cn.mcai.network.ConfigUpdatePayload;
import cn.mcai.network.AiStatusPayload;
import cn.mcai.network.ControlEffectPayload;
import cn.mcai.network.RevealPayload;
import cn.mcai.network.TtsAudioPayload;
import cn.mcai.network.McAiNetworking;
import cn.mcai.network.TestRequestPayload;
import cn.mcai.network.TestResultPayload;
import cn.mcai.network.TriggerEventPayload;
import cn.mcai.network.TtsTestPayload;
import cn.mcai.network.VoiceScanPayload;
import cn.mcai.platform.McAiPlatform;
import cn.mcai.platform.NetworkRegistrar;
import cn.mcai.platform.Platform;
import cn.mcai.platform.ServerHooks;
import cn.mcai.session.AiDirector;
import cn.mcai.session.AiStatus;
import cn.mcai.session.FreezeController;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetActionBarTextPacket;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

public final class McAiMod {
    public static final String MOD_ID = "mcai";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    private static volatile McAiConfig config;
    private static volatile ActionLibrary actions;
    private static volatile AiDirector director;
    private static volatile PersonaPresets personas;

    /** 隐身木棍等物品侧安全访问 director（AI 没启动时返回空）。 */
    public static java.util.Optional<AiDirector> directorForStealth() {
        return java.util.Optional.ofNullable(director);
    }

    public static AiDirector director() {
        return director;
    }

    public static McAiConfig config() {
        return config;
    }

    /** 当前 AI 名字，供 HUD、聊天记录等模块读取；配置未加载时给默认值。 */
    public static String displayName() {
        McAiConfig current = config;
        return current == null ? McAiConfig.DEFAULT_NAME : current.name();
    }

    /**
     * 是否是这个世界的主人：单人存档（含对局域网开放）的房主，
     * 或配置 {@code hostNames} 名单里的人——独立服务端没有“房主”概念，只能靠名单。
     */
    public static boolean isHost(ServerPlayer player) {
        if (player == null) {
            return false;
        }
        String name = player.getGameProfile().getName();
        if (name != null && McAiConfig.hostNames().contains(name.toLowerCase(java.util.Locale.ROOT))) {
            return true;
        }
        MinecraftServer server = player.getServer();
        if (server == null) {
            return false;
        }
        var hostProfile = server.getSingleplayerProfile();
        if (hostProfile != null && hostProfile.getName() != null) {
            return hostProfile.getName().equalsIgnoreCase(player.getGameProfile().getName());
        }
        return false;
    }

    /**
     * 加载器入口调用这一处：先装平台实现，再初始化配置、网络、事件、命令。
     *
     * <p>Fabric 的 {@code ModInitializer} 与 NeoForge 的 {@code @Mod} 构造函数都只做这一件事，
     * 之后的所有逻辑都在 common 里，两边完全一致。</p>
     */
    public static void init(Platform platform, ServerHooks hooks, NetworkRegistrar network) {
        McAiPlatform.install(platform);
        McItems.register(platform);
        config = McAiConfig.getInstance();
        GameEventLog.setAiName(config.name());
        actions = new ActionLibrary(platform.configDir().resolve("mcai-actions.json"));
        personas = new PersonaPresets(platform.configDir().resolve("mcai-personas.json"));
        LOGGER.info("Loaded {} AI action templates on {}",
                actions.all().size(), platform.loaderName());
        registerNetwork(network);
        registerGameEvents(hooks);
        registerCommands(hooks);
    }

    private static void registerNetwork(NetworkRegistrar network) {
        network.c2s(ConfigRequestPayload.TYPE, ConfigRequestPayload.STREAM_CODEC,
                (payload, player) -> sendConfig(player));

        network.c2s(ConfigUpdatePayload.TYPE, ConfigUpdatePayload.STREAM_CODEC,
                (payload, player) -> updateConfig(player, payload));

        network.c2s(TestRequestPayload.TYPE, TestRequestPayload.STREAM_CODEC,
                (payload, player) -> runConnectionTest(player, payload));

        network.c2s(TriggerEventPayload.TYPE, TriggerEventPayload.STREAM_CODEC,
                (payload, player) -> triggerEvent(player));

        network.c2s(PersonaAdminPayload.TYPE, PersonaAdminPayload.STREAM_CODEC,
                (payload, player) -> handlePersona(player, payload));

        network.c2s(VoiceScanPayload.TYPE, VoiceScanPayload.STREAM_CODEC,
                (payload, player) -> handleVoiceScan(player, payload.path()));

        network.c2s(ResetDefaultsPayload.TYPE, ResetDefaultsPayload.STREAM_CODEC,
                (payload, player) -> handleReset(player, payload.section()));

        network.c2s(ActionAdminPayload.TYPE, ActionAdminPayload.STREAM_CODEC,
                (payload, player) -> handleActionAdmin(player, payload));

        network.c2s(TtsTestPayload.TYPE, TtsTestPayload.STREAM_CODEC,
                (payload, player) -> {
                    AiDirector current = director;
                    if (current == null) {
                        player.sendSystemMessage(Component.literal("AI 服务尚未启动。"));
                        return;
                    }
                    if (!canEdit(player)) {
                        player.sendSystemMessage(Component.literal("只有管理员可以测试语音。"));
                        return;
                    }
                    current.testVoice(player);
                });

        // 服务端只登记这些 S2C 类型（真正处理在客户端），否则发不出去
        network.s2c(ConfigSyncPayload.TYPE, ConfigSyncPayload.STREAM_CODEC);
        network.s2c(ControlEffectPayload.TYPE, ControlEffectPayload.STREAM_CODEC);
        network.s2c(AiStatusPayload.TYPE, AiStatusPayload.STREAM_CODEC);
        network.s2c(TestResultPayload.TYPE, TestResultPayload.STREAM_CODEC);
        network.s2c(RevealPayload.TYPE, RevealPayload.STREAM_CODEC);
        network.s2c(TtsAudioPayload.TYPE, TtsAudioPayload.STREAM_CODEC);
        network.s2c(SpeechPayload.TYPE, SpeechPayload.STREAM_CODEC);
        network.s2c(SpeechStreamPayload.TYPE, SpeechStreamPayload.STREAM_CODEC);
        network.s2c(ActionListPayload.TYPE, ActionListPayload.STREAM_CODEC);
        network.s2c(PersonaListPayload.TYPE, PersonaListPayload.STREAM_CODEC);
    }

    /** 人物预设：列表对所有人开放，增删要管理员。 */
    private static void handlePersona(ServerPlayer player, PersonaAdminPayload payload) {
        if (player == null) {
            return;
        }
        String op = payload.op();
        if ("list".equals(op)) {
            sendPersonaList(player);
            return;
        }
        if (!canEdit(player)) {
            player.sendSystemMessage(Component.literal("只有管理员可以管理人物预设。"));
            sendPersonaList(player, "✗ 只有管理员可以管理人物预设");
            return;
        }
        String result;
        boolean ok = true;
        try {
            switch (op) {
                case "save" -> {
                    boolean existed = personas.find(payload.name()) != null;
                    PersonaPresets.Preset saved = personas.save(payload.name(), payload.prompt());
                    result = (existed ? "已更新预设「" : "已新建预设「") + saved.name()
                            + "」，可以直接用了";
                }
                case "delete" -> {
                    personas.delete(payload.name());
                    result = "已删除预设「" + payload.name() + "」";
                }
                default -> {
                    ok = false;
                    result = "未知的预设操作：" + op;
                }
            }
        } catch (RuntimeException exception) {
            ok = false;
            result = "没存上：" + exception.getMessage();
        }
        player.sendSystemMessage(Component.literal(result));
        // 结果同时塞进清单包里，面板状态行直接显示，不用去翻聊天记录
        sendPersonaList(player, ok ? "✓ " + result : "✗ " + result);
    }

    private static void sendPersonaList(ServerPlayer player) {
        sendPersonaList(player, "");
    }

    private static void sendPersonaList(ServerPlayer player, String message) {
        if (player == null || personas == null
                || !McAiPlatform.get().canSend(player, PersonaListPayload.TYPE)) {
            return;
        }
        com.google.gson.JsonArray array = new com.google.gson.JsonArray();
        for (PersonaPresets.Preset preset : personas.all()) {
            com.google.gson.JsonObject o = new com.google.gson.JsonObject();
            o.addProperty("name", preset.name());
            o.addProperty("prompt", preset.prompt());
            o.addProperty("builtin", preset.builtin());
            array.add(o);
        }
        McAiPlatform.get().sendToPlayer(player,
                new PersonaListPayload(array.toString(), array.size(), message));
    }

    /**
     * 面板底部的“恢复默认”：按当前页只重置那一摊，然后重新推配置（面板会原地刷新）。
     *
     * <p>三页各自独立：模型页不动裁决节奏，语音页不动密钥和已扫描的音色，
     * 免得“恢复默认”顺手把玩家的 Key 或音色目录清掉。</p>
     */
    private static void handleReset(ServerPlayer player, String section) {
        if (player == null) {
            return;
        }
        if (!canEdit(player)) {
            player.sendSystemMessage(Component.literal("只有管理员可以恢复默认参数。"));
            return;
        }
        String summary = applyReset(section);
        player.sendSystemMessage(Component.literal(summary));
        sendConfig(player);
    }

    /** 真正重置配置、让 AI 立刻读到新值，返回一句给人看的摘要。 */
    private static String applyReset(String section) {
        String key = section == null ? "" : section.strip().toLowerCase(java.util.Locale.ROOT);
        String summary;
        switch (key) {
            case ResetDefaultsPayload.MODEL -> {
                var next = config.resetModel();
                summary = "模型页已恢复默认：接口 " + next.endpoint() + "｜模型 " + next.model()
                        + "（API Key 与人设保留）";
            }
            case ResetDefaultsPayload.VOICE -> {
                var next = config.resetVoice();
                summary = "语音页已恢复默认：接口 " + next.tts().endpoint() + "｜音量 "
                        + next.tts().volumePercent() + "%（密钥与已扫描的音色保留）";
            }
            case ResetDefaultsPayload.FLOW -> {
                var next = config.resetFlow();
                summary = "表现页已恢复默认：" + next.flow().freezeSummary();
            }
            default -> {
                var next = config.resetPace();
                summary = "裁决页已恢复默认：抽牌间隔 " + next.cycleSeconds() + " 秒｜开口 "
                        + next.pleaSeconds() + " 秒｜轮数 " + next.maxPleadRounds()
                        + "｜抽牌 " + next.drawCount();
            }
        }
        AiDirector current = director;
        if (current != null) {
            current.onConfigChanged();
        }
        return summary;
    }

    /** 状态行里的冻结补充说明：能倒计时就说还剩几秒，说不准就只说“计时中”。 */
    private static String freezeDetail(AiDirector director) {
        int left = director == null ? 0 : director.freezeSecondsLeft();
        if (left > 0) {
            return "（还剩 " + left + " 秒）";
        }
        if (left < 0) {
            return "（时长未知，正在等模型）";
        }
        return "";
    }

    /** {@code /mcai reset [model|pace|voice]}：和面板底部那颗按钮走同一套逻辑。 */
    private static int resetFromCommand(CommandSourceStack source, String section) {
        String summary = applyReset(section);
        source.sendSuccess(() -> Component.literal(summary), false);
        return 1;
    }

    /** 指令库的列表/保存/删除/启停/重载。 */
    private static void handleActionAdmin(ServerPlayer player, ActionAdminPayload payload) {
        if (player == null) {
            return;
        }
        // 清单本身允许所有人只读查看；增删改仍要求管理员
        if ("list".equals(payload.op())) {
            sendActionList(player);
            return;
        }
        if (!canEdit(player)) {
            player.sendSystemMessage(Component.literal("只有管理员可以管理指令库。"));
            return;
        }
        String message = null;
        try {
            switch (payload.op()) {
                case "list" -> { }
                case "save" -> {
                    ActionDefinition action = ActionLibrary.parseDefinition(payload.json());
                    actions.upsertCustom(action);
                    message = "已保存指令「" + action.title() + "」（" + action.id() + "）";
                }
                case "delete" -> {
                    actions.deleteCustom(payload.id());
                    message = "已删除指令 " + payload.id();
                }
                case "toggle" -> {
                    actions.setEnabled(payload.id(), payload.enabled());
                    message = (payload.enabled() ? "已启用 " : "已停用 ") + payload.id();
                }
                case "reload" -> {
                    actions.reload();
                    message = "指令库已重载：" + actions.all().size() + " 条可用";
                }
                default -> message = "未知操作：" + payload.op();
            }
        } catch (RuntimeException exception) {
            message = "指令库：" + exception.getMessage();
        }
        if (message != null) {
            player.sendSystemMessage(Component.literal(message));
        }
        sendActionList(player);
    }

    /** 把完整清单发给客户端（含参数，方便编辑）。 */
    private static void sendActionList(ServerPlayer player) {
        if (player == null || !McAiPlatform.get().canSend(player, ActionListPayload.TYPE)) {
            return;
        }
        com.google.gson.JsonArray array = new com.google.gson.JsonArray();
        for (ActionDefinition action : actions.everything()) {
            com.google.gson.JsonObject o = new com.google.gson.JsonObject();
            o.addProperty("id", action.id());
            o.addProperty("title", action.title());
            o.addProperty("description", action.description());
            o.addProperty("alignment", action.alignment().name().toLowerCase(java.util.Locale.ROOT));
            o.addProperty("targetMode", action.targetMode().name());
            o.addProperty("executor", action.executor().name());
            o.addProperty("enabled", action.enabled());
            o.addProperty("custom", actions.isCustom(action.id()));
            o.add("parameters", com.google.gson.JsonParser.parseString(
                    new com.google.gson.Gson().toJson(action.parameters())));
            array.add(o);
        }
        McAiPlatform.get().sendToPlayer(player, new ActionListPayload(array.toString(),
                array.size(), actions.all().size()));
    }

    private static void sendConfig(ServerPlayer player) {
        sendConfig(player, "");
    }

    /** 推配置给面板；{@code message} 会显示在面板状态行（例如扫描音色目录的结果）。 */
    private static void sendConfig(ServerPlayer player, String message) {
        McAiConfig.Snapshot snapshot = config.snapshot();
        McAiPlatform.get().sendToPlayer(player, new ConfigSyncPayload(
                config.editableJson(),
                snapshot.tts().voices().stream().map(TtsVoice::name).toList(),
                canEdit(player), !snapshot.apiKey().isBlank(),
                !snapshot.tts().apiKey().isBlank(), message == null ? "" : message));
        AiStatus.sendTo(player);
    }

    /** 玩家在面板里选了音色目录并点「扫描」。 */
    private static void handleVoiceScan(ServerPlayer player, String path) {
        if (player == null) {
            return;
        }
        if (!canEdit(player)) {
            player.sendSystemMessage(Component.literal("只有管理员可以设置音色目录。"));
            sendConfig(player, "✗ 只有管理员可以设置音色目录");
            return;
        }
        try {
            int count = config.scanVoiceRoot(path);
            String message = count == 0
                    ? "✗ 这个目录里没找到音色：需要同一个角色目录下同时有 .ckpt、.pth 和参考音频"
                    : "✓ 已扫描到 " + count + " 个音色，下次启动会自动扫这个目录";
            player.sendSystemMessage(Component.literal(message));
            sendConfig(player, message);
        } catch (IllegalArgumentException exception) {
            player.sendSystemMessage(Component.literal("扫描失败：" + exception.getMessage()));
            sendConfig(player, "✗ " + exception.getMessage());
        }
    }

    private static void updateConfig(ServerPlayer player, ConfigUpdatePayload payload) {
        if (!canEdit(player)) {
            player.sendSystemMessage(Component.literal("你没有修改 AI 人设的权限。"));
            return;
        }
        try {
            var editable = McAiConfig.parseEditable(payload.json());
            config.updateEditable(editable);
            cn.mcai.event.GameEventLog.setAiName(config.name());
            AiDirector current = director;
            if (current != null) {
                current.onConfigChanged();
            }
            AiStatus.sendTo(player);
            player.sendSystemMessage(Component.literal("AI 配置已保存。"));
            String wanted = editable.voice();
            if (config.tts().provider() == TtsProvider.GPT_SOVITS
                    && wanted != null && !wanted.isBlank()
                    && !wanted.equalsIgnoreCase(config.tts().activeVoiceName())) {
                switchVoice(wanted, message -> player.sendSystemMessage(Component.literal(message)));
            }
        } catch (IllegalArgumentException exception) {
            player.sendSystemMessage(Component.literal("配置未保存：" + exception.getMessage()));
        }
    }

    /** 切换音色：先让 GPT-SoVITS 加载权重，成功后再写入配置并重建语音客户端。 */
    static void switchVoice(String name, java.util.function.Consumer<String> report) {
        AiDirector current = director;
        if (current == null) {
            report.accept("AI 服务尚未启动。");
            return;
        }
        TtsSettings tts = config.tts();
        if (tts.voices().isEmpty()) {
            report.accept(tts.voiceRoot().isBlank()
                    ? "还没选音色目录：在面板「语音」页填一个目录点扫描，或用 /mcai voice dir <路径>"
                    : "这个目录里没扫到音色：" + tts.voiceRoot());
            return;
        }
        TtsVoice voice = tts.findVoice(name);
        if (voice == null) {
            report.accept("没有叫「" + name + "」的音色。可用：" + voiceNames(tts));
            return;
        }
        if (!voice.usable()) {
            report.accept("音色「" + voice.name() + "」缺少权重或参考音频，无法使用。");
            return;
        }
        if (voice.name().equalsIgnoreCase(tts.activeVoiceName())) {
            report.accept("当前已经是「" + voice.name() + "」。");
            return;
        }
        report.accept("正在切换到「" + voice.name() + "」，需要几秒加载权重…");
        current.applyVoice(voice, report);
    }

    static String voiceNames(TtsSettings tts) {
        return tts.voices().stream().map(TtsVoice::name).reduce((a, b) -> a + "、" + b).orElse("无");
    }

    /** 改语音合成参数：写配置、重建客户端并重新预热。 */
    private static void applyTtsTuning(CommandSourceStack source, double speed,
                                       int batchSize, int sampleSteps) {
        try {
            config.applyTtsTuning(speed, batchSize, sampleSteps);
        } catch (IllegalArgumentException exception) {
            source.sendFailure(Component.literal("参数没保存：" + exception.getMessage()));
            return;
        }
        TtsSettings tts = config.tts();
        AiDirector current = director;
        if (current != null) {
            current.onConfigChanged();
        }
        source.sendSuccess(() -> Component.literal(
                "语音参数已更新：语速 " + String.format(java.util.Locale.ROOT, "%.2f", tts.speed())
                        + "，batch " + tts.batchSize()
                        + "，steps " + tts.sampleSteps()
                        + "（正在重新预热，稍等一两秒再说话）"), false);
    }

    /** /mcai act <id> [玩家]：管理员手动试放一条指令，便于预览 175 条效果。 */
    /** 调试用：按实体 id 在主世界里找第一只活的生物。 */
    private static LivingEntity findMob(MinecraftServer server, String id) {
        if (server == null) {
            return null;
        }
        for (var entity : server.overworld().getAllEntities()) {
            if (!(entity.isAlive() && entity instanceof LivingEntity living)) {
                continue;
            }
            var key = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
            // 不带命名空间时默认 minecraft，所以 "cow" 和 "minecraft:cow" 都能匹配
            String full = key.toString();
            String bare = full.substring(full.indexOf(':') + 1);
            if (full.equals(id) || (key.getNamespace().equals("minecraft") && bare.equals(id))) {
                return living;
            }
        }
        return null;
    }

    private static int runAction(CommandSourceStack source, String id, String playerName) {
        AiDirector current = director;
        if (current == null) {
            source.sendFailure(Component.literal("AI 服务尚未启动。"));
            return 0;
        }
        var action = actions.get(id);
        if (action == null) {
            source.sendFailure(Component.literal("没有这条指令：" + id));
            return 0;
        }
        List<ServerPlayer> targets = new ArrayList<>();
        if (playerName == null) {
            targets.addAll(source.getServer().getPlayerList().getPlayers());
        } else {
            ServerPlayer target = source.getServer().getPlayerList().getPlayerByName(playerName);
            if (target == null) {
                source.sendFailure(Component.literal("玩家不在线：" + playerName));
                return 0;
            }
            targets.add(target);
        }
        if (targets.isEmpty()) {
            source.sendFailure(Component.literal("没有可作用的目标。"));
            return 0;
        }
        try {
            cn.mcai.action.GameActionExecutor.execute(source.getServer(), action, targets);
            source.sendSuccess(() -> Component.literal("已执行 " + action.title() + " → "
                    + targets.stream().map(ServerPlayer::getScoreboardName)
                    .reduce((a, b) -> a + "、" + b).orElse("无")), true);
            return 1;
        } catch (RuntimeException exception) {
            source.sendFailure(Component.literal("执行失败：" + exception.getMessage()));
            return 0;
        }
    }

    /** 面板上的“测试连接”：用当前填写的地址发一次极短请求，不会改动正式配置。 */
    private static void runConnectionTest(ServerPlayer player, TestRequestPayload payload) {
        if (player == null) {
            return;
        }
        if (!canEdit(player)) {
            McAiPlatform.get().sendToPlayer(player, new TestResultPayload(false, "只有管理员可以测试接口。", 0L));
            return;
        }
        String endpoint;
        try {
            endpoint = McAiConfig.requireValidEndpoint(payload.endpoint());
        } catch (IllegalArgumentException exception) {
            McAiPlatform.get().sendToPlayer(player, new TestResultPayload(
                    false, "接口地址无效：" + exception.getMessage(), 0L));
            return;
        }

        MinecraftServer server = player.getServer();
        McAiConfig.Snapshot snapshot = config.snapshot();
        ThinkingLevel level = ThinkingLevel.fromOrdinal(payload.thinkingLevel());
        String model = payload.model() == null || payload.model().isBlank()
                ? snapshot.model() : payload.model().strip();
        // 面板里的 Key 留空表示“用已保存的那个”，否则云端接口会拿空 Key 去测
        String key = payload.apiKey() == null || payload.apiKey().isBlank()
                ? snapshot.apiKey() : payload.apiKey().strip();
        AiClient probe = AiClient.create(endpoint, model,
                Math.min(20, snapshot.requestTimeoutSeconds()), level, key);
        long started = System.nanoTime();
        probe.ping()
                .orTimeout(20L, TimeUnit.SECONDS)
                .whenComplete((reply, error) -> {
                    long latency = (System.nanoTime() - started) / 1_000_000L;
                    String message;
                    boolean ok;
                    if (error != null) {
                        ok = false;
                        message = "失败：" + briefError(error);
                    } else {
                        ok = true;
                        String clean = reply == null ? "" : reply.replaceAll("\\s+", " ").strip();
                        message = clean.isEmpty() ? "连接成功（模型返回空文本）" : "连接成功：" + clean;
                    }
                    if (server == null || player.hasDisconnected()) {
                        return;
                    }
                    server.execute(() -> McAiPlatform.get().sendToPlayer(player,
                            new TestResultPayload(ok, truncate(message, 280), latency)));
                });
    }

    private static void triggerEvent(ServerPlayer player) {
        if (player == null) {
            return;
        }
        if (!canEdit(player)) {
            player.sendSystemMessage(Component.literal("只有管理员可以立即触发裁决。"));
            return;
        }
        AiDirector current = director;
        if (current == null) {
            player.sendSystemMessage(Component.literal("AI 服务尚未启动。"));
            return;
        }
        try {
            current.startNow();
            player.sendSystemMessage(Component.literal("已立即开始一轮 AI 裁决。"));
        } catch (IllegalStateException exception) {
            player.sendSystemMessage(Component.literal("无法开始：" + exception.getMessage()));
        }
    }

    private static boolean canEdit(ServerPlayer player) {
        if (player == null) {
            return false;
        }
        if (player.hasPermissions(2)) {
            return true;
        }
        MinecraftServer server = player.getServer();
        if (server == null || !server.isSingleplayer()) {
            return false;
        }
        // 单人存档的房主始终可编辑：即使关闭作弊、或已开放局域网给朋友
        if (isHost(player)) {
            return true;
        }
        return server.getPlayerList().getPlayers().size() == 1;
    }

    private static boolean canAdmin(CommandSourceStack source) {
        if (source.hasPermission(2)) {
            return true;
        }
        ServerPlayer player = source.getPlayer();
        return player != null && canEdit(player);
    }

    private static void registerGameEvents(ServerHooks hooks) {
        hooks.onServerStarted(server -> {
            GameEventLog memory = new GameEventLog();
            director = new AiDirector(server, actions, config, memory);
            LOGGER.info("AI director started");
        });

        hooks.onServerStopping(server -> {
            AiDirector current = director;
            director = null;
            if (current != null) {
                current.shutdown();
            } else {
                FreezeController.unfreeze(server);
            }
            AiStatus.reset(server);
            ForgetRitual.reset();
            ForgetStun.reset();
            RecoverRitual.reset();
            cn.mcai.item.StealthToggleRitual.reset();
            cn.mcai.item.StealthState.clearAll();
            LOCK_HINT_AT.clear();
        });

        hooks.onServerTick(server -> {
            // 效果到期还原必须无条件运行：以前挂在 AiDirector.tick() 里，
            // AI 没连上/被关掉时整条 tick 都不跑，体型改写就永久留下了。
            GameActionExecutor.tick(server);
            ForgetRitual.tick(server);
            ForgetStun.tick(server);
            RecoverRitual.tick(server);
            cn.mcai.item.StealthToggleRitual.tick(server);
            // 隐身战甲每 10 秒刷新一次药效与速度档位
            if (server.getTickCount() % cn.mcai.item.StealthArmorEffects.checkTicks() == 0) {
                for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                    cn.mcai.item.StealthArmorEffects.tick10(player);
                }
            }
            AiDirector current = director;
            if (current == null) {
                if (FreezeController.isFrozen()) {
                    FreezeController.unfreeze(server);
                }
                return;
            }
            try {
                current.tick();
            } catch (RuntimeException exception) {
                LOGGER.error("AI director tick failed; restoring the game", exception);
                current.cancel("内部错误，安全解除冻结");
            }
        });

        hooks.onChat((sender, message) -> {
            AiDirector current = director;
            if (current != null) {
                current.onPlayerChat(sender, message);
            }
        });

        // 被遗忘之刃震住的实体不能还手
        hooks.allowDamage(damage -> !(damage.source().getEntity() instanceof LivingEntity attacker
                && ForgetStun.isStunned(attacker)));

        hooks.afterDamage(damage -> {
            LivingEntity entity = damage.entity();
            DamageSource source = damage.source();
            if (!damage.blocked() && damage.damageTaken() > 0.0F
                    && source.getDirectEntity() instanceof Player attacker
                    && McItems.isForgetBlade(attacker.getMainHandItem())) {
                // 遗忘之刃命中：目标低头转圈 3 秒，期间无法移动也无法还手
                ForgetStun.apply(entity);
            }
            if (entity instanceof ServerPlayer player && !damage.blocked()
                    && damage.damageTaken() > 0.0F) {
                AiDirector current = director;
                if (current != null) {
                    current.memory().damage(player, source, damage.damageTaken());
                }
            }
        });

        hooks.afterDeath((entity, source) -> {
            // 复活会换 ServerPlayer 对象，临时改动必须跟着这一命一起结束
            if (entity instanceof ServerPlayer serverPlayer) {
                GameActionExecutor.clearPlayerEffects(serverPlayer);
            }
            AiDirector current = director;
            if (current != null) {
                current.memory().death(entity, source);
            }
        });

        hooks.afterBlockBreak(event -> {
            if (event.level() != null && !event.level().isClientSide()
                    && event.player() instanceof ServerPlayer serverPlayer) {
                AiDirector current = director;
                if (current != null) {
                    current.memory().blockBroken(serverPlayer, event.player().getMainHandItem(),
                            event.pos(), event.state());
                }
            }
        });

        hooks.onPlayerJoin(player -> {
            AiDirector current = director;
            if (current != null) {
                current.memory().playerJoined(player);
            }
        });

        hooks.onPlayerLeave(player -> {
            // 隐身状态不跨退出保留；下次进来是全新身份
            cn.mcai.item.StealthState.clear(player.getUUID(), player.getScoreboardName());
            cn.mcai.item.StealthToggleRitual.clear(player);
            AiDirector current = director;
            if (current != null) {
                current.memory().playerLeft(player);
            }
        });

        registerRefreshHooks(hooks);
    }

    // ------------------------------------------------------------------ 刷新系列

    /** 锁定提示的节流：连续挖同一格时别把 actionbar 刷爆。 */
    private static final Map<UUID, Long> LOCK_HINT_AT = new HashMap<>();

    private static void registerRefreshHooks(ServerHooks hooks) {
        // 挖满 5 次：连方块都不让破（圣镐不是“挖不动矿”，是整个挖掘功能锁住）
        hooks.beforeBlockBreak(event -> {
            if (event.level() == null || !(event.player() instanceof ServerPlayer player)) {
                return true;
            }
            ItemStack tool = player.getMainHandItem();
            if (!McItems.isRefreshPickaxe(tool) || !RefreshState.isLocked(tool)) {
                return true;
            }
            hintLocked(player);
            return false;
        });

        // 挖掉任意方块：计数 +1，并在原处把同一个方块放回去（掉落已经正常结算过了）。
        // 这是圣镐的副作用：石头、泥土、玻璃、箱子……挖完都在，只有掉落物留下。
        hooks.afterBlockBreak(event -> {
            if (event.level() == null || !(event.player() instanceof ServerPlayer player)) {
                return;
            }
            ItemStack tool = player.getMainHandItem();
            if (!McItems.isRefreshPickaxe(tool)) {
                return;
            }
            int used = RefreshState.usedCount(tool);
            if (used >= RefreshState.MAX_MINES) {
                return;
            }
            used += 1;
            RefreshState.setUsedCount(tool, used);

            // 原处重生：同一方块、同一状态（深层矿也还原成深层矿）
            event.level().setBlockAndUpdate(event.pos(), event.state());
            refreshBreakFx(event.level(), event.pos());

            int left = RefreshState.MAX_MINES - used;
            if (left <= 0) {
                actionBar(player, "刷新圣镐已用尽 · 按住右键 20 秒恢复", ChatFormatting.RED);
            } else {
                actionBar(player, "方块已重生 · 还能挖 " + left + " 次", ChatFormatting.AQUA);
            }
        });
    }

    /** 挖掘瞬间的特效：紫罗兰附魔粒子 + 青白色光刺 + 晶簇音。 */
    private static void refreshBreakFx(ServerLevel level, BlockPos pos) {
        double x = pos.getX() + 0.5;
        double y = pos.getY() + 0.5;
        double z = pos.getZ() + 0.5;
        level.sendParticles(ParticleTypes.ENCHANT, x, y, z,
                16, 0.45, 0.45, 0.45, 0.02);
        level.sendParticles(ParticleTypes.END_ROD, x, y, z,
                10, 0.35, 0.35, 0.35, 0.05);
        level.playSound(null, pos, SoundEvents.AMETHYST_BLOCK_CHIME,
                SoundSource.BLOCKS, 0.5F, 1.7F);
    }

    private static void hintLocked(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        long now = server == null ? 0L : server.getTickCount();
        Long last = LOCK_HINT_AT.get(player.getUUID());
        if (last != null && now - last < 20L) {
            return;
        }
        LOCK_HINT_AT.put(player.getUUID(), now);
        actionBar(player, "刷新圣镐已锁定 · 按住右键 20 秒恢复", ChatFormatting.RED);
    }

    private static void actionBar(ServerPlayer player, String text, ChatFormatting color) {
        player.connection.send(new ClientboundSetActionBarTextPacket(
                Component.literal(text).withStyle(color)));
    }

    private static void registerCommands(ServerHooks hooks) {
        hooks.onRegisterCommands(dispatcher ->
                dispatcher.register(Commands.literal("mcai")
                        .then(Commands.literal("name")
                                .requires(McAiMod::canAdmin)
                                .executes(context -> {
                                    context.getSource().sendSuccess(() -> Component.literal(
                                            "当前名字：" + config.name()
                                                    + "（用法：/mcai name <新名字>）"), false);
                                    return 1;
                                })
                                .then(Commands.argument("新名字", StringArgumentType.greedyString())
                                        .executes(context -> {
                                            String raw = StringArgumentType.getString(context,
                                                    "新名字");
                                            var editable = McAiConfig.parseEditable(
                                                    config.editableJson());
                                            String name = McAiConfig.sanitizeName(raw);
                                            config.updateEditable(new cn.mcai.config.EditableConfig(
                                                    editable.endpoint(), editable.model(),
                                                    editable.provider(), editable.apiKey(),
                                                    editable.prompt(), editable.enabled(),
                                                    editable.thinkingLevel(), editable.ttsEnabled(),
                                                    editable.voice(), editable.cycleSeconds(),
                                                    editable.pleaSeconds(),
                                                    editable.maxPleadRounds(), editable.drawCount(),
                                                    editable.autoChatMinSeconds(),
                                                    editable.autoChatMaxSeconds(),
                                                    editable.requestTimeoutSeconds(),
                                                    editable.maxChatTokens(),
                                                    editable.maxDecisionTokens(),
                                                    editable.ttsEndpoint(),
                                                    editable.ttsProvider(),
                                                    editable.ttsApiKey(), editable.ttsModel(),
                                                    editable.ttsApiVoice(), editable.ttsVolume(),
                                                    editable.freezeOnRoll(),
                                                    editable.freezeOnThinking(),
                                                    editable.freezeOnPlead(),
                                                    editable.freezeTimer(),
                                                    editable.outputMode(), editable.revealCps(),
                                                    name));
                                            cn.mcai.event.GameEventLog.setAiName(name);
                                            context.getSource().sendSuccess(() -> Component.literal(
                                                    "名字已改为「" + name + "」，广播、HUD 与面板标题都会跟着变。"),
                                                    true);
                                            return 1;
                                        })))
                        .then(Commands.literal("reset")
                                .requires(McAiMod::canAdmin)
                                .executes(context -> resetFromCommand(context.getSource(), "pace"))
                                .then(Commands.argument("section", StringArgumentType.word())
                                        .executes(context -> resetFromCommand(
                                                context.getSource(),
                                                StringArgumentType.getString(context, "section")))))
                        .then(Commands.literal("persona")
                                .requires(McAiMod::canAdmin)
                                .executes(context -> {
                                    StringBuilder builder = new StringBuilder("人物预设：\n");
                                    for (PersonaPresets.Preset preset : personas.all()) {
                                        builder.append(preset.builtin() ? "- [官方] " : "- ")
                                                .append(preset.name()).append('\n');
                                    }
                                    builder.append("用法：/mcai persona save <名字>（存当前人设）"
                                            + " / delete <名字>");
                                    String text = builder.toString().stripTrailing();
                                    context.getSource().sendSuccess(
                                            () -> Component.literal(text), false);
                                    return 1;
                                })
                                .then(Commands.literal("save")
                                        .then(Commands.argument("名字", StringArgumentType.greedyString())
                                                .executes(context -> {
                                                    String name = StringArgumentType.getString(
                                                            context, "名字");
                                                    try {
                                                        personas.save(name, config.prompt());
                                                    } catch (RuntimeException e) {
                                                        context.getSource().sendFailure(
                                                                Component.literal(e.getMessage()));
                                                        return 0;
                                                    }
                                                    context.getSource().sendSuccess(
                                                            () -> Component.literal(
                                                                    "已保存人物预设「" + name + "」"),
                                                            false);
                                                    return 1;
                                                })))
                                .then(Commands.literal("delete")
                                        .then(Commands.argument("名字", StringArgumentType.greedyString())
                                                .executes(context -> {
                                                    String name = StringArgumentType.getString(
                                                            context, "名字");
                                                    try {
                                                        personas.delete(name);
                                                    } catch (RuntimeException e) {
                                                        context.getSource().sendFailure(
                                                                Component.literal(e.getMessage()));
                                                        return 0;
                                                    }
                                                    context.getSource().sendSuccess(
                                                            () -> Component.literal(
                                                                    "已删除人物预设「" + name + "」"),
                                                            false);
                                                    return 1;
                                                }))))
                        .then(Commands.literal("settings")
                                .requires(McAiMod::canAdmin)
                                .executes(context -> {
                                    McAiConfig.Snapshot s = config.snapshot();
                                    String text = "名字 " + s.name()
                                            + "\n裁决间隔 " + s.cycleSeconds()
                                            + "s｜开口 " + s.pleaSeconds()
                                            + "s｜轮数 " + s.maxPleadRounds()
                                            + "｜抽牌 " + s.drawCount()
                                            + "｜自主发言 " + s.autoChatMinSeconds() + "–"
                                            + s.autoChatMaxSeconds()
                                            + "s｜超时 " + s.requestTimeoutSeconds()
                                            + "s｜token " + s.maxChatTokens() + "/"
                                            + s.maxDecisionTokens()
                                            + "\n模型 " + s.provider() + "｜" + s.endpoint()
                                            + "｜" + s.model()
                                            + "｜Key " + (s.apiKey().isBlank() ? "未配置" : "已配置")
                                            + "\n语音 " + s.tts().provider() + "｜"
                                            + s.tts().endpoint() + "｜音色 " + s.tts().activeVoiceName()
                                            + "｜音量 " + s.tts().volumePercent() + "%"
                                            + "｜Key " + (s.tts().apiKey().isBlank() ? "未配置" : "已配置");
                                    context.getSource().sendSuccess(() -> Component.literal(text), false);
                                    return 1;
                                }))
                        .then(Commands.literal("ping")
                                .requires(McAiMod::canAdmin)
                                .executes(context -> {
                                    AiClient probe = AiClient.fromConfig(config.snapshot());
                                    long started = System.nanoTime();
                                    probe.ping().orTimeout(20L, TimeUnit.SECONDS)
                                            .whenComplete((reply, error) -> {
                                                long ms = (System.nanoTime() - started) / 1_000_000L;
                                                String message = error == null
                                                        ? "连接成功（" + ms + " ms）：" + truncate(reply, 120)
                                                        : "连接失败：" + briefError(error);
                                                context.getSource().getServer().execute(() ->
                                                        context.getSource().sendSuccess(
                                                                () -> Component.literal(message), false));
                                            });
                                    context.getSource().sendSuccess(
                                            () -> Component.literal("正在测试当前接口…"), false);
                                    return 1;
                                }))
                        .then(Commands.literal("actions")
                                .requires(McAiMod::canAdmin)
                                .executes(context -> {
                                    context.getSource().sendSuccess(() -> Component.literal(
                                            "指令库：可用 " + actions.all().size() + " / 共 "
                                                    + actions.everything().size()
                                                    + " 条；自定义 "
                                                    + actions.everything().stream()
                                                    .filter(a -> actions.isCustom(a.id())).count()
                                                    + " 条。子命令：list / info <id> / enable <id> <true|false>"
                                                    + " / delete <id> / add <json> / reload"), false);
                                    return 1;
                                })
                                .then(Commands.literal("list")
                                        .executes(context -> {
                                            StringBuilder builder = new StringBuilder();
                                            int shown = 0;
                                            for (ActionDefinition action : actions.everything()) {
                                                if (shown++ >= 30) {
                                                    builder.append("…（共 ")
                                                            .append(actions.everything().size())
                                                            .append(" 条，完整清单在 O 面板的指令库）\n");
                                                    break;
                                                }
                                                builder.append(action.enabled() ? "✔ " : "✘ ")
                                                        .append(action.id()).append("｜")
                                                        .append(action.title()).append("｜")
                                                        .append(action.alignment().name())
                                                        .append(action.enabled() ? "" : "（已停用）")
                                                        .append("\n");
                                            }
                                            String text = builder.toString().stripTrailing();
                                            context.getSource().sendSuccess(
                                                    () -> Component.literal(text), false);
                                            return 1;
                                        }))
                                .then(Commands.literal("info")
                                        .then(Commands.argument("id", StringArgumentType.word())
                                                .executes(context -> {
                                                    String id = StringArgumentType.getString(context, "id");
                                                    ActionDefinition action = actions.get(id);
                                                    if (action == null) {
                                                        context.getSource().sendFailure(
                                                                Component.literal("没有这条指令：" + id));
                                                        return 0;
                                                    }
                                                    String json = new com.google.gson.GsonBuilder()
                                                            .setPrettyPrinting().create().toJson(action);
                                                    context.getSource().sendSuccess(
                                                            () -> Component.literal(json), false);
                                                    return 1;
                                                })))
                                .then(Commands.literal("enable")
                                        .then(Commands.argument("id", StringArgumentType.word())
                                                .then(Commands.argument("值", BoolArgumentType.bool())
                                                        .executes(context -> {
                                                            String id = StringArgumentType.getString(context, "id");
                                                            boolean value = BoolArgumentType.getBool(context, "值");
                                                            try {
                                                                actions.setEnabled(id, value);
                                                            } catch (RuntimeException e) {
                                                                context.getSource().sendFailure(
                                                                        Component.literal(e.getMessage()));
                                                                return 0;
                                                            }
                                                            context.getSource().sendSuccess(() -> Component.literal(
                                                                    (value ? "已启用 " : "已停用 ") + id), false);
                                                            return 1;
                                                        }))))
                                .then(Commands.literal("delete")
                                        .then(Commands.argument("id", StringArgumentType.word())
                                                .executes(context -> {
                                                    String id = StringArgumentType.getString(context, "id");
                                                    try {
                                                        actions.deleteCustom(id);
                                                    } catch (RuntimeException e) {
                                                        context.getSource().sendFailure(
                                                                Component.literal(e.getMessage()));
                                                        return 0;
                                                    }
                                                    context.getSource().sendSuccess(
                                                            () -> Component.literal("已删除 " + id), false);
                                                    return 1;
                                                })))
                                .then(Commands.literal("add")
                                        .then(Commands.argument("json", StringArgumentType.greedyString())
                                                .executes(context -> {
                                                    String json = StringArgumentType.getString(context, "json");
                                                    try {
                                                        ActionDefinition action = ActionLibrary.parseDefinition(json);
                                                        actions.upsertCustom(action);
                                                        context.getSource().sendSuccess(() -> Component.literal(
                                                                "已保存指令 " + action.id() + "，当前可用 "
                                                                        + actions.all().size() + " 条"), false);
                                                    } catch (RuntimeException e) {
                                                        context.getSource().sendFailure(
                                                                Component.literal("保存失败：" + e.getMessage()));
                                                        return 0;
                                                    }
                                                    return 1;
                                                })))
                                .then(Commands.literal("reload")
                                        .executes(context -> {
                                            actions.reload();
                                            context.getSource().sendSuccess(() -> Component.literal(
                                                    "指令库已重载，可用 " + actions.all().size() + " 条"), false);
                                            return 1;
                                        })))
                        .then(Commands.literal("status")
                                .executes(context -> {
                                    AiDirector current = requireDirector(context.getSource());
                                    context.getSource().sendSuccess(() -> Component.literal(
                                            "AI 状态：" + current.stateName()
                                                    + "，距下次事件约 " + current.secondsUntilEvent()
                                                    + " 秒，世界冻结=" + FreezeController.isFrozen()
                                                    + freezeDetail(current)), false);
                                    return 1;
                                }))
                        .then(Commands.literal("cards")
                                .executes(context -> {
                                    AiDirector current = requireDirector(context.getSource());
                                    current.showCards(context.getSource().getPlayerOrException());
                                    return 1;
                                }))
                        .then(Commands.literal("memory")
                                .executes(context -> {
                                    AiDirector current = requireDirector(context.getSource());
                                    context.getSource().sendSuccess(
                                            () -> Component.literal(current.memorySummary()), false);
                                    return 1;
                                }))
                        .then(Commands.literal("tts")
                                .requires(McAiMod::canAdmin)
                                .executes(context -> {
                                    AiDirector current = requireDirector(context.getSource());
                                    current.diagnoseVoice(message -> context.getSource()
                                            .sendSuccess(() -> Component.literal(message), false));
                                    return 1;
                                })
                                .then(Commands.literal("bench")
                                        .executes(context -> {
                                            AiDirector current = requireDirector(context.getSource());
                                            CommandSourceStack source = context.getSource();
                                            current.benchmarkVoice(message -> source.sendSuccess(
                                                    () -> Component.literal(message), false));
                                            return 1;
                                        }))
                                .then(Commands.literal("speed")
                                        .then(Commands.argument("值",
                                                        DoubleArgumentType.doubleArg(
                                                                TtsSettings.MIN_SPEED,
                                                                TtsSettings.MAX_SPEED))
                                                .executes(context -> {
                                                    TtsSettings tts = config.tts();
                                                    applyTtsTuning(context.getSource(),
                                                            DoubleArgumentType.getDouble(context, "值"),
                                                            tts.batchSize(), tts.sampleSteps());
                                                    return 1;
                                                })))
                                .then(Commands.literal("batch")
                                        .then(Commands.argument("值",
                                                        IntegerArgumentType.integer(
                                                                TtsSettings.MIN_BATCH_SIZE,
                                                                TtsSettings.MAX_BATCH_SIZE))
                                                .executes(context -> {
                                                    TtsSettings tts = config.tts();
                                                    applyTtsTuning(context.getSource(), tts.speed(),
                                                            IntegerArgumentType.getInteger(context, "值"),
                                                            tts.sampleSteps());
                                                    return 1;
                                                })))
                                .then(Commands.literal("steps")
                                        .then(Commands.argument("值",
                                                        IntegerArgumentType.integer(
                                                                TtsSettings.MIN_SAMPLE_STEPS,
                                                                TtsSettings.MAX_SAMPLE_STEPS))
                                                .executes(context -> {
                                                    TtsSettings tts = config.tts();
                                                    applyTtsTuning(context.getSource(), tts.speed(),
                                                            tts.batchSize(),
                                                            IntegerArgumentType.getInteger(context, "值"));
                                                    return 1;
                                                }))))
                        .then(Commands.literal("events")
                                .requires(McAiMod::canAdmin)
                                .executes(context -> {
                                    AiDirector current = requireDirector(context.getSource());
                                    String events = current.memory().debugView(12);
                                    context.getSource().sendSuccess(
                                            () -> Component.literal("事件优先级（括号内为权重）：\n"
                                                    + events), false);
                                    return 1;
                                }))
                        .then(Commands.literal("tags")
                                .requires(McAiMod::canAdmin)
                                .executes(context -> {
                                    MinecraftServer server = context.getSource().getServer();
                                    StringBuilder builder = new StringBuilder(
                                            "隐性标签（只在提示词里，玩家界面看不到）：\n");
                                    for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                                        builder.append("- ").append(player.getScoreboardName())
                                                .append("：")
                                                .append(PlayerTags.describe(server, player))
                                                .append('\n');
                                    }
                                    String text = builder.toString().stripTrailing();
                                    context.getSource().sendSuccess(
                                            () -> Component.literal(text), false);
                                    return 1;
                                }))
                        .then(Commands.literal("rules")
                                .executes(context -> {
                                    context.getSource().sendSuccess(() -> Component.literal("""
                                            效果边界（超出即拒绝执行，到期自动撤销）：
                                            状态 善意/中立 ≤120s、恶意 ≤60s｜属性 ≤60s｜反向操作 ≤60s
                                            粒子 ≤15s｜横幅 ≤30s｜字幕 ≤8s｜坐骑 ≤60s、不可叠加
                                            天气 ≤90s｜召唤 ≤12 只｜宠物 ≤3 只
                                            敌对召唤物 60s 消失（善意也一样）｜恶意召唤的无害生物 120s
                                            善意/中立召唤的无害生物和宠物永久保留，模组不计数也不删除
                                            临时召唤物同时存在 ≤32 只
                                            物品转换 ≤16 个且只换已有物品
                                            不写方块、不拆建筑、不删档。详见 docs/效果边界规则.md"""), false);
                                    return 1;
                                }))
                        .then(Commands.literal("forget")
                                .requires(McAiMod::canAdmin)
                                .executes(context -> {
                                    AiDirector current = requireDirector(context.getSource());
                                    current.forgetEverything(context.getSource().getTextName());
                                    context.getSource().sendSuccess(() -> Component.literal(
                                            "已抹除「" + config.name() + "」的记忆（第 " + current.forgetCount()
                                                    + " 次）。"), false);
                                    return 1;
                                }))
                        .then(Commands.literal("act")
                                .requires(McAiMod::canAdmin)
                                .then(Commands.argument("id", StringArgumentType.word())
                                        .executes(context -> runAction(context.getSource(),
                                                StringArgumentType.getString(context, "id"), null))
                                        .then(Commands.argument("玩家", StringArgumentType.word())
                                                .executes(context -> runAction(context.getSource(),
                                                        StringArgumentType.getString(context, "id"),
                                                        StringArgumentType.getString(context, "玩家"))))))
                        .then(Commands.literal("stun")
                                .requires(McAiMod::canAdmin)
                                .executes(context -> {
                                    List<ServerPlayer> players = context.getSource().getServer()
                                            .getPlayerList().getPlayers();
                                    players.forEach(ForgetStun::apply);
                                    List<ServerPlayer> targets = List.copyOf(players);
                                    context.getSource().sendSuccess(() -> Component.literal(
                                            "已让 " + targets.size() + " 名在线玩家失神 3 秒（测试遗忘之刃的命中效果）"),
                                            false);
                                    return 1;
                                })
                                .then(Commands.literal("mob")
                                        .then(Commands.argument("id", StringArgumentType.word())
                                                .executes(context -> {
                                                    String id = StringArgumentType.getString(context, "id");
                                                    LivingEntity victim = findMob(context.getSource().getServer(), id);
                                                    if (victim == null) {
                                                        context.getSource().sendSuccess(() -> Component.literal(
                                                                "没找到 " + id + "（只搜索主世界已加载的生物；写 cow 或 minecraft:cow 都行）"), false);
                                                        return 0;
                                                    }
                                                    ForgetStun.apply(victim);
                                                    context.getSource().sendSuccess(() -> Component.literal(
                                                            "已让 " + id + " 失神 3 秒"), false);
                                                    return 1;
                                                }))))
                        .then(Commands.literal("voice")
                                .executes(context -> {
                                    TtsSettings tts = config.tts();
                                    if (tts.voiceRoot().isBlank()) {
                                        context.getSource().sendSuccess(() -> Component.literal(
                                                "还没选音色目录。用法：/mcai voice dir <目录>，"
                                                        + "或直接在面板「语音」页填"), false);
                                        return 1;
                                    }
                                    if (tts.voices().isEmpty()) {
                                        context.getSource().sendSuccess(() -> Component.literal(
                                                "目录 " + tts.voiceRoot() + " 里没扫到音色。"
                                                        + "用 /mcai voice scan 重扫"), false);
                                        return 1;
                                    }
                                    context.getSource().sendSuccess(() -> Component.literal(
                                            "目录：" + tts.voiceRoot()
                                                    + "｜当前音色：" + tts.activeVoiceName()
                                                    + "｜可切换：" + voiceNames(tts)
                                                    + "｜用法：/mcai voice <名称>"), false);
                                    return 1;
                                })
                                .then(Commands.literal("scan")
                                        .requires(McAiMod::canAdmin)
                                        .executes(context -> {
                                            TtsSettings tts = config.tts();
                                            if (tts.voiceRoot().isBlank()) {
                                                context.getSource().sendSuccess(() -> Component.literal(
                                                        "还没选音色目录。用法：/mcai voice dir <目录>"), false);
                                                return 1;
                                            }
                                            config.refreshVoices(true);
                                            TtsSettings now = config.tts();
                                            context.getSource().sendSuccess(() -> Component.literal(
                                                    "已重新扫描 " + now.voiceRoot() + "，共 "
                                                            + now.voices().size() + " 个音色："
                                                            + voiceNames(now)), false);
                                            return 1;
                                        }))
                                .then(Commands.literal("dir")
                                        .requires(McAiMod::canAdmin)
                                        .then(Commands.argument("目录", StringArgumentType.greedyString())
                                                .executes(context -> {
                                                    String path = StringArgumentType.getString(
                                                            context, "目录");
                                                    try {
                                                        int count = config.scanVoiceRoot(path);
                                                        TtsSettings now = config.tts();
                                                        context.getSource().sendSuccess(() -> Component.literal(
                                                                "已设置音色目录 " + now.voiceRoot()
                                                                        + "，扫到 " + count
                                                                        + " 个音色：" + voiceNames(now)),
                                                                false);
                                                    } catch (IllegalArgumentException e) {
                                                        context.getSource().sendFailure(
                                                                Component.literal(e.getMessage()));
                                                        return 0;
                                                    }
                                                    return 1;
                                                })))
                                .then(Commands.argument("名称", StringArgumentType.greedyString())
                                        .requires(McAiMod::canAdmin)
                                        .executes(context -> {
                                            switchVoice(StringArgumentType.getString(context, "名称"),
                                                    message -> context.getSource().sendSuccess(
                                                            () -> Component.literal(message), false));
                                            return 1;
                                        })))
                        .then(Commands.literal("now")
                                .requires(McAiMod::canAdmin)
                                .executes(context -> {
                                    try {
                                        requireDirector(context.getSource()).startNow();
                                    } catch (IllegalStateException exception) {
                                        context.getSource().sendFailure(
                                                Component.literal("无法开始：" + exception.getMessage()));
                                        return 0;
                                    }
                                    context.getSource().sendSuccess(
                                            () -> Component.literal("已立即开始一轮 AI 裁决。"), false);
                                    return 1;
                                }))
                        .then(Commands.literal("cancel")
                                .requires(McAiMod::canAdmin)
                                .executes(context -> {
                                    requireDirector(context.getSource()).cancel("管理员取消了本轮裁决");
                                    context.getSource().sendSuccess(
                                            () -> Component.literal("已取消 AI 裁决并解除冻结。"), false);
                                    return 1;
                                }))
                        .then(Commands.literal("reload")
                                .requires(McAiMod::canAdmin)
                                .executes(context -> {
                                    config.load();
                                    AiDirector current = requireDirector(context.getSource());
                                    current.onConfigChanged();
                                    context.getSource().sendSuccess(
                                            () -> Component.literal("AI 配置已重新读取。"), false);
                                    return 1;
                                }))));
    }

    private static AiDirector requireDirector(CommandSourceStack source) {
        AiDirector current = director;
        if (current == null) {
            throw new IllegalStateException("AI 服务尚未启动");
        }
        return current;
    }

    private static String briefError(Throwable error) {
        Throwable cause = error;
        while (cause.getCause() != null && (cause instanceof java.util.concurrent.CompletionException
                || cause instanceof java.util.concurrent.ExecutionException)) {
            cause = cause.getCause();
        }
        String message = cause.getMessage();
        return cause.getClass().getSimpleName() + (message == null ? "" : ": " + truncate(message, 160));
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return "";
        }
        return value.length() <= max ? value : value.substring(0, max) + "…";
    }
}
