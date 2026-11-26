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

    public static void clear() {
        phase = AiPhase.IDLE;
        detail = "待命";
        stateName = "正常";
        secondsToEvent = -1;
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
        String main = (name.isBlank() ? "界灵" : name) + " · " + (busy()
                ? phase.label() + String.format(Locale.ROOT, " %.1fs", elapsedSeconds())
                : (frozen() ? "静默" : "空闲"));
        String sub = frozen() ? stateName + (detail.isBlank() ? "" : " · " + detail) : detail;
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
