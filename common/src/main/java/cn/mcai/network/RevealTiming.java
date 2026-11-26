package cn.mcai.network;

/**
 * 抽卡动画与服务端裁决的共用时间轴。
 *
 * <p>服务端和客户端必须用同一份数值：动画没播完就让 AI 选牌，
 * 玩家会看不到自己抽到了什么。</p>
 */
public final class RevealTiming {
    /** 五张牌全部翻面并停留后自动关闭的时间（客户端 RevealScreen 使用）。 */
    public static final long ROLL_CLOSE_MS = 6_500L;
    /** 动画结束后再留出的缓冲，让玩家看清牌面。 */
    public static final long DECISION_DELAY_MS = 3_000L;
    /** 事件开始到发起 AI 裁决的总等待。 */
    public static final long DECISION_AFTER_ROLL_MS = ROLL_CLOSE_MS + DECISION_DELAY_MS;

    private RevealTiming() {
    }
}
