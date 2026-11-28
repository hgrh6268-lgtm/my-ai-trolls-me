package cn.mcai.client;

import cn.mcai.ai.SpeechTiming;
import cn.mcai.network.SpeechPayload;
import cn.mcai.network.SpeechStreamPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * 屏幕下方的“字幕”，两种来法：
 *
 * <ul>
 *   <li>{@link #push}：服务端给了全文和时长，客户端按节奏铺（等语音后匀速）；</li>
 *   <li>{@link #pushStream}：模型写到哪就显示到哪，客户端不自己算节奏（跟随模型流式）。</li>
 * </ul>
 *
 * <p>流式那句总是优先：它一来就把正在铺/排队的旧句子顶掉，因为“模型正在说的话”
 * 永远比“上一句的动画”重要。</p>
 */
public final class ClientSpeech {

    /** 铺完后停留再淡出的时间。 */
    private static final long FADE_MS = 700L;
    /** 流式那句多久没更新就认为断了（模型挂了/服务端崩了），别把字永远钉在屏幕上。 */
    private static final long LIVE_TIMEOUT_MS = 20_000L;
    private static final int MAX_LINES = 3;
    private static final int MAX_WIDTH = 260;
    private static final int LINE_H = 10;

    private static final Deque<Line> QUEUE = new ArrayDeque<>();
    private static Line current;
    /** 正在跟模型流的那一句。 */
    private static Line live;

    private ClientSpeech() {
    }

    private static final class Line {
        final long id;
        /** 流式时会不断被替换成“最新全文”。 */
        String text;
        final int durationMs;
        final long startedAt;
        boolean streaming;
        boolean done;
        long doneAt;
        long updatedAt;

        Line(long id, String text, int durationMs, long startedAt) {
            this.id = id;
            this.text = text;
            this.durationMs = Math.max(0, durationMs);
            this.startedAt = startedAt;
            this.updatedAt = startedAt;
        }
    }

    /** 收到一句要铺的台词（服务端算好时长）。 */
    public static void push(SpeechPayload payload) {
        if (payload == null || payload.text() == null || payload.text().isBlank()) {
            return;
        }
        if (current != null && current.id == payload.id()) {
            return;
        }
        for (Line queued : QUEUE) {
            if (queued.id == payload.id()) {
                return;
            }
        }
        // 队伍太长说明屏幕根本来不及说（或者玩家一直开着面板），丢最旧的
        while (QUEUE.size() >= 4) {
            QUEUE.pollFirst();
        }
        QUEUE.addLast(new Line(payload.id(), payload.text(), payload.durationMs(),
                System.nanoTime()));
    }

    /**
     * 收到流式台词的最新快照：原样显示，不自己算节奏。
     *
     * <p>同一 id 的快照原地替换（所以丢包/重发都不会错位）；空文本表示“这句作废，清屏”；</p>
     */
    public static void pushStream(SpeechStreamPayload payload) {
        if (payload == null) {
            return;
        }
        long now = System.nanoTime();
        String text = payload.text() == null ? "" : payload.text().strip();
        boolean sameLine = live != null && live.id == payload.id();
        if (!sameLine) {
            if (text.isEmpty()) {
                return; // 新的一句但还没吐出字：屏幕上什么都不用做
            }
            live = new Line(payload.id(), text, 0, now);
            live.streaming = true;
            // 流式优先：正在铺的旧句和排队的旧句都让位（它们已经/即将进聊天栏）
            current = null;
            QUEUE.clear();
        } else if (text.isEmpty()) {
            live = null; // 服务端撤回这句（模型改口/SILENT/请求失败）
            return;
        } else {
            live.text = text;
            live.updatedAt = now;
        }
        if (payload.done()) {
            live.done = true;
            live.doneAt = now;
        }
    }

    /** 有台词在排队/播放（面板和调试用）。 */
    public static boolean active() {
        return live != null || current != null || !QUEUE.isEmpty();
    }

    public static void clear() {
        QUEUE.clear();
        current = null;
        live = null;
    }

    public static void render(GuiGraphics graphics) {
        Minecraft client = Minecraft.getInstance();
        if (client.player == null || client.options.hideGui || client.screen != null) {
            // 面板/聊天界面开着时不铺：排队等关掉再继续，别把字铺在看不见的地方
            return;
        }
        long now = System.nanoTime();
        if (live != null) {
            long idle = (now - live.updatedAt) / 1_000_000L;
            if (!live.done && idle > LIVE_TIMEOUT_MS) {
                live = null; // 流断了：别把半句话永远钉在屏幕上
            } else {
                long fadeElapsed = live.done ? (now - live.doneAt) / 1_000_000L : 0L;
                if (live.done && fadeElapsed >= FADE_MS) {
                    live = null;
                } else {
                    // 模型写到哪就显示到哪，不按时间推进；太长时滚到最后三行
                    draw(client, graphics, live.text, fadeElapsed, true);
                    return;
                }
            }
        }
        if (current == null) {
            current = QUEUE.pollFirst();
            if (current == null) {
                return;
            }
        }
        long elapsedMs = (now - current.startedAt) / 1_000_000L;
        int shown = SpeechTiming.visibleChars(current.text.length(), elapsedMs,
                current.durationMs);
        String visible = current.text.substring(0, Math.max(0, Math.min(shown,
                current.text.length())));
        boolean done = elapsedMs >= current.durationMs;

        if (done) {
            shown = current.text.length();
            visible = current.text;
        }
        if (!visible.isEmpty()) {
            draw(client, graphics, visible, done ? elapsedMs - current.durationMs : 0L, false);
        }
        if (done && elapsedMs - current.durationMs >= FADE_MS) {
            current = null;
        }
    }

    private static void draw(Minecraft client, GuiGraphics graphics, String visible,
                             long fadeElapsed, boolean tail) {
        int maxWidth = Math.min(MAX_WIDTH, graphics.guiWidth() - 40);
        java.util.List<String> lines = tail
                ? wrapTail(client, visible, maxWidth) : wrap(client, visible, maxWidth);
        int boxH = lines.size() * LINE_H + 6;
        int boxW = 0;
        for (String line : lines) {
            boxW = Math.max(boxW, client.font.width(line));
        }
        boxW += 12;
        // 这是兜底通道（聊天栏插不进去时才走）：位置贴左下角、聊天区上方，
        // 绝对不放屏幕正中——那是玩家明确说不要的样子。
        int x = 4;
        int y = Math.max(4, graphics.guiHeight() - 96 - boxH);

        float fade = 1.0f;
        if (fadeElapsed > 0) {
            fade = Math.max(0.0f, 1.0f - fadeElapsed / (float) FADE_MS);
        }
        int alpha = (int) (0xB0 * fade) << 24;
        graphics.fill(x, y, x + boxW, y + boxH, alpha);
        int textColor = ((int) (0xFF * fade) << 24) | 0xE8EFF8;
        int lineY = y + 4;
        for (String line : lines) {
            graphics.drawString(client.font, line,
                    x + (boxW - client.font.width(line)) / 2, lineY, textColor, true);
            lineY += LINE_H;
        }
    }

    /**
     * 流式用：折完行只显示**最后**三行。
     *
     * <p>接力打字时字一直在后面长，屏幕只留前三行的话，说到一半就卡在第一屏不动了。
     * 这里让画面跟着最新的话走（开头被顶掉的加个省略号）。</p>
     */
    private static java.util.List<String> wrapTail(Minecraft client, String text, int maxWidth) {
        java.util.List<String> all = new java.util.ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            line.append(c);
            if (client.font.width(line.toString()) > maxWidth) {
                line.deleteCharAt(line.length() - 1);
                if (line.length() == 0) {
                    line.append(c);
                }
                all.add(line.toString());
                line.setLength(0);
            }
        }
        if (line.length() > 0) {
            all.add(line.toString());
        }
        if (all.isEmpty()) {
            all.add("");
        }
        if (all.size() <= MAX_LINES) {
            return all;
        }
        java.util.List<String> last = new java.util.ArrayList<>(
                all.subList(all.size() - MAX_LINES, all.size()));
        String first = last.get(0);
        while (!first.isEmpty() && client.font.width("…" + first) > maxWidth) {
            first = first.substring(1);
        }
        last.set(0, "…" + first);
        return last;
    }

    /** 按像素宽度折行，最多 {@link #MAX_LINES} 行；放不下就用省略号收尾。 */
    private static java.util.List<String> wrap(Minecraft client, String text, int maxWidth) {
        java.util.List<String> lines = new java.util.ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            line.append(c);
            if (client.font.width(line.toString()) > maxWidth) {
                line.deleteCharAt(line.length() - 1);
                if (line.length() == 0) {
                    line.append(c);
                }
                lines.add(line.toString().strip());
                line.setLength(0);
                if (lines.size() == MAX_LINES) {
                    // 还有剩的就截断，最后一个可见行加省略号
                    String last = lines.remove(lines.size() - 1);
                    while (!last.isEmpty() && client.font.width(last + "…") > maxWidth) {
                        last = last.substring(0, last.length() - 1);
                    }
                    lines.add(last + "…");
                    return lines;
                }
            }
        }
        if (line.length() > 0) {
            lines.add(line.toString().strip());
        }
        if (lines.isEmpty()) {
            lines.add("");
        }
        return lines;
    }
}
