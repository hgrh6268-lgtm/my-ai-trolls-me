package cn.mcai.config;

/**
 * 面板提交的可编辑配置（客户端 → 服务端）。
 *
 * <p>字段都是“人能改的东西”；服务端收到后会逐项校验、夹到合法区间再写入 {@link McAiConfig.Snapshot}。
 * 用 JSON 传输，后续加设置项不必再改网络包结构。</p>
 *
 * <p>{@code apiKey} 留空表示“保持原有密钥不变”，填 {@code -} 表示清除；
 * 服务端永远不会把密钥原文回传给客户端。</p>
 */
public record EditableConfig(
        String endpoint,
        String model,
        String provider,
        String apiKey,
        String prompt,
        boolean enabled,
        String thinkingLevel,
        boolean ttsEnabled,
        String voice,
        int cycleSeconds,
        int pleaSeconds,
        int maxPleadRounds,
        int drawCount,
        int autoChatMinSeconds,
        int autoChatMaxSeconds,
        int requestTimeoutSeconds,
        int maxChatTokens,
        int maxDecisionTokens,
        String ttsEndpoint,
        String ttsProvider,
        String ttsApiKey,
        String ttsModel,
        String ttsApiVoice,
        int ttsVolume,
        /** 「表现」页：摊牌 / 思考 / 求情三个阶段的冻结开关。 */
        boolean freezeOnRoll,
        boolean freezeOnThinking,
        boolean freezeOnPlead,
        /** 「表现」页：冻结时在屏幕上显示倒计时。 */
        boolean freezeTimer,
        /** 台词显示方式（OFF / VOICE_SYNC）与匀速字速（字/秒）。 */
        String outputMode,
        int revealCps,
        String name
) {
}
