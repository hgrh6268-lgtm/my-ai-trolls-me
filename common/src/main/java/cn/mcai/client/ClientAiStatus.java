package cn.mcai.client;

import cn.mcai.network.AiPhase;
import cn.mcai.network.AiStatusPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;

import java.util.Locale;

/**
 * 客户端保存的 AI 状态：面板读取它显示“读取中 / 思考中 / 写作中”，
 * HUD 也用它画一行实时提示。
 */
public final class ClientAiStatus {
    private static volatile AiPhase phase = AiPhase.IDLE;
    private static volatile String detail = "待命";
    private static volatile String stateName = "正常";
    private static volatile int secondsToEvent = -1;
    /** 服务端给的“这段冻结还剩几秒”：负 = 说不准，0 = 没冻结。 */
    private static volatile int freezeRemaining = 0;
    /** 玩家在「表现」页有没有开“冻结倒计时”。 */
    private static volatile boolean freezeTimerOn = true;
    /** 收到这条状态的时间：倒计时在本地走，不用服务端每秒推送。 */
    private static volatile long freezeSince = System.nanoTime();
    /** 这一段冻结最长是多久（求情阶段刚开局时的那条状态），只用来画进度条。 */
    private static volatile int freezeTotal = 0;
    private static volatile String name = "";
    private static volatile long phaseSince = System.nanoTime();
    private static volatile long updatedAt = System.nanoTime();

    private ClientAiStatus() {
    }

    public static void apply(AiStatusPayload payload) {
        if (payload == null) {
            return;
        }
        if (payload.phase() != phase) {
            phaseSince = System.nanoTime();
        }
        phase = payload.phase();
        detail = payload.detail() == null ? "" : payload.detail();
        stateName = payload.stateName() == null ? "" : payload.stateName();
        secondsToEvent = payload.secondsToEvent();
        freezeRemaining = payload.freezeRemaining();
        freezeTimerOn = payload.freezeTimer();
        freezeSince = System.nanoTime();
        boolean nowFrozen = payload.stateName() != null && payload.stateName().contains("冻结");
        if (!nowFrozen) {
            freezeTotal = 0;
        } else if (freezeRemaining > freezeTotal) {
            // 求情刚开局那条状态是满秒数，后面不会再变长
            freezeTotal = freezeRemaining;
        }
        name = payload.name() == null ? "" : payload.name();
        updatedAt = payload.phase() == AiPhase.IDLE ? 0L : System.nanoTime();
    }

    public static String name() {
        return name;
    }

    public static AiPhase phase() {
        return phase;
    }

    public static String phaseLabel() {
        return phase.label();
    }

    public static String detail() {
        return detail;
    }

    public static String stateName() {
        return stateName;
    }

    public static int secondsToEvent() {
        return secondsToEvent;
    }

    public static boolean busy() {
        return phase != AiPhase.IDLE;
    }

    public static boolean frozen() {
        return stateName.contains("冻结");
    }

    /**
     * 冻结倒计时要显示的数字。
     *
     * @return {@code >=1} 还剩几秒（求情阶段）；{@code -1} 冻结中但时长说不准（AI 思考阶段），
     *         客户端改显示已经停了多久；{@code -2} 不显示（没冻结、或者玩家关了倒计时）
     */
    public static int freezeSecondsLeft() {
        if (!frozen() || !freezeTimerOn || freezeRemaining == 0) {
            return -2;
        }
        if (freezeRemaining < 0) {
            return -1;
        }
        double elapsed = (System.nanoTime() - freezeSince) / 1_000_000_000.0;
        return Math.max(1, (int) Math.ceil(freezeRemaining - elapsed));
    }

    /** 这一段已经停了多久（倒计时说不准的时候用）。 */
    public static double freezeElapsedSeconds() {
        return (System.nanoTime() - freezeSince) / 1_000_000_000.0;
    }

    /** 进度条用：这一段冻结最长多少秒。 */
    public static int freezeTotalSeconds() {
        return freezeTotal;
    }

    public static double elapsedSeconds() {
        return (System.nanoTime() - phaseSince) / 1_000_000_000.0;
    }

    public static boolean recentlyActive() {
        return (System.nanoTime() - updatedAt) < 6_000_000_000L;
    }

    public static int color() {
        return switch (phase) {
            case READING -> 0xFF7FDBFF;
            case THINKING -> 0xFFFFD166;
            case WRITING -> 0xFF9BE564;
            case SPEAKING -> 0xFFFFB86B;
            case TESTING -> 0xFFC792EA;
            case ERROR -> 0xFFFF6B6B;
            case IDLE -> 0xFFB9C2CC;
        };
    }

    /**
     * 冻结倒计时：世界停着的时候在物品栏上方显示一行，给个进度条。
     *
     * <p>求情阶段是准确倒计时；AI 思考阶段没有固定时限，如实显示“已停 N 秒”，
     * 不拿假数字糊弄人。</p>
     */
    public static void renderFreezeTimer(GuiGraphics graphics) {
        Minecraft client = Minecraft.getInstance();
        if (client.player == null || client.options.hideGui || client.screen != null) {
            return;
        }
        int left = freezeSecondsLeft();
        if (left == -2) {
            return;
        }
        String text = left >= 0
                ? "世界冻结 · 求情 " + left + " 秒"
                : "世界冻结 · 已停 " + (int) Math.floor(freezeElapsedSeconds()) + " 秒";
        int width = client.font.width(text);
        int boxW = Math.max(width + 18, 96);
        int x = (graphics.guiWidth() - boxW) / 2;
        // 顶部居中、Boss 血条下面那一条：既不挡准星，也不和左下角聊天抢地方
        int y = 22;
        graphics.fill(x, y, x + boxW, y + 18, 0x99000000);
        graphics.fill(x, y, x + 2, y + 18, 0xFF5AA9E6);
        graphics.drawString(client.font, text, x + 9, y + 4, 0xFFA8D8FF, false);
        if (left >= 0 && freezeTotal > 0) {
            int barW = boxW - 18;
            int filled = (int) (barW * Math.min(1.0, left / (double) freezeTotal));
            graphics.fill(x + 9, y + 15, x + 9 + barW, y + 17, 0x55A8D8FF);
            graphics.fill(x + 9, y + 15, x + 9 + Math.max(1, filled), y + 17, 0xFF5AA9E6);
        }
    }

    public static void clear() {
        phase = AiPhase.IDLE;
        detail = "待命";
        stateName = "正常";
        secondsToEvent = -1;
        freezeRemaining = 0;
        freezeTotal = 0;
        phaseSince = System.nanoTime();
        updatedAt = 0L;
    }

    /** 游戏内 HUD：左上角两行状态，避开左下角聊天与顶部中央的 Boss 血条。 */
    public static void renderHud(GuiGraphics graphics) {
        Minecraft client = Minecraft.getInstance();
        if (client.player == null || client.options.hideGui || client.screen != null) {
            return;
        }
        if (!busy() && !recentlyActive() && !frozen()) {
            return;
        }

        int x = 6;
        int y = 6;
        // 三个阶段可以各自冻/不冻，所以“结算中”这件事要看 stateName，不能只看冻没冻
        boolean inSession = stateName != null && !stateName.isBlank() && !"正常".equals(stateName);
        String main = (name.isBlank() ? "界灵" : name) + " · " + (busy()
                ? phase.label() + String.format(Locale.ROOT, " %.1fs", elapsedSeconds())
                : (frozen() ? "静默" : (inSession ? "裁决中" : "空闲")));
        String sub = inSession
                ? stateName + (detail.isBlank() ? "" : " · " + detail) : detail;
        sub = trim(sub, 26);

        int width = client.font.width(main);
        if (!sub.isBlank()) {
            width = Math.max(width, client.font.width(sub));
        }
        width = Math.min(width, 260);
        int height = sub.isBlank() ? 11 : 22;

        graphics.fill(x - 3, y - 3, x + width + 4, y + height, 0x99000000);
        graphics.fill(x - 3, y - 3, x - 2, y + height, color());
        graphics.drawString(client.font, main, x, y, color(), false);
        if (!sub.isBlank()) {
            graphics.drawString(client.font, sub, x, y + 11, 0xFFB9C2CC, false);
        }
    }

    public static String trim(String value, int max) {
        if (value == null) {
            return "";
        }
        String clean = value.replace('\n', ' ').strip();
        return clean.length() <= max ? clean : clean.substring(0, max) + "…";
    }
}
