package cn.mcai.client;

import cn.mcai.ai.SpeechTiming;
import cn.mcai.client.mixin.ChatComponentAccess;
import cn.mcai.network.SpeechPayload;
import cn.mcai.network.SpeechStreamPayload;
import net.minecraft.ChatFormatting;
import net.minecraft.client.GuiMessage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;

/**
 * 把 AI 的台词写进**游戏自带聊天栏**，看起来就像它正在打字。
 *
 * <p>两条来路共用一套机制：</p>
 * <ul>
 *   <li>{@link #push}：跟随模型流式——模型写多少就显示多少；</li>
 *   <li>{@link #pushPaced}：等语音后匀速——客户端按服务端给的时长自己推进。</li>
 * </ul>
 *
 * <p>做法：每次更新都是"把自己上一条从聊天记录里撤掉，再插一条新的"，
 * 所以位置、灰色样式、底色、淡出、历史记录全都和它平时说话一样——因为那条确实是聊天消息。</p>
 *
 * <p><b>定稿由服务端负责</b>：收到 {@code done} 时客户端把自己那行动画撤掉，
 * 服务端紧接着发一条真正的聊天消息。这样即使某台客户端插不进去，
 * 聊天栏里也一定有内容，不会出现"屏幕上有字、聊天栏什么都没有"。</p>
 *
 * <p>通道优先级：{@link ChatComponentAccess}（Mixin，正式环境名字正确）
 * → 反射（dev / NeoForge 的 named 名）→ 都不行就退回屏幕下方字幕。</p>
 */
public final class ClientChatSpeech {

    private static final Logger LOGGER = LoggerFactory.getLogger("mcai-chat-speech");

    /** 原版聊天历史上限（{@code ChatComponent.MAX_CHAT_HISTORY}）：超了从最旧的丢。 */
    private static final int MAX_HISTORY = 100;

    /** 两条通道都失败后就不再试了（每 70ms 抛一次异常会把日志刷爆）。 */
    private static boolean unavailable;
    private static boolean announced;
    private static Field allMessagesField;
    private static Method refreshMethod;

    /** 正在聊天栏里“长”的那一行；null 表示当前没有动画。 */
    private static Line current;

    private ClientChatSpeech() {
    }

    /** 一句正在聊天栏里长出来的台词。 */
    private static final class Line {
        final long id;
        final String prefix;
        /** 当前应该是的全文（流式时每个快照替换）。 */
        String text;
        /** 0＝跟随模型，不由客户端推进。 */
        final int durationMs;
        final long startedAt;
        String shown = "";
        GuiMessage message;
        /** 已经铺到全文了：不再推进，但引用留着等 {@code done} 撤掉。 */
        boolean finished;

        Line(long id, String prefix, String text, int durationMs, long startedAt) {
            this.id = id;
            this.prefix = prefix;
            this.text = text;
            this.durationMs = Math.max(0, durationMs);
            this.startedAt = startedAt;
        }
    }

    // ------------------------------------------------------------------ 跟随模型

    /**
     * 处理一条流式快照（跟随模型流式）。
     *
     * @return true＝已经写进聊天栏；false＝这条路走不通，调用方请退回屏幕字幕
     */
    public static boolean push(SpeechStreamPayload payload) {
        if (payload == null || unavailable) {
            return false;
        }
        Minecraft client = Minecraft.getInstance();
        if (client.gui == null) {
            return false;
        }
        ChatComponent chat = client.gui.getChat();
        String text = payload.text() == null ? "" : payload.text().strip();
        String prefix = payload.prefix() == null ? "" : payload.prefix();
        try {
            if (payload.done()) {
                // 服务端马上会发真正的聊天消息，动画那行让位
                withdraw(chat, payload.id());
                return true;
            }
            if (text.isEmpty()) {
                withdraw(chat, payload.id());
                return true;
            }
            Line line = current;
            if (line == null || line.id != payload.id()) {
                withdraw(chat, payload.id());
                line = new Line(payload.id(), prefix, text, 0, System.nanoTime());
                current = line;
            } else if (text.equals(line.shown)) {
                return true; // 和屏幕上一样，别白撤一次（撤+插会让聊天栏抖）
            }
            line.text = text;
            line.shown = text;
            line.message = replace(chat, line.message, prefix, text);
            return true;
        } catch (Throwable error) {
            fail(error);
            return false;
        }
    }

    // ------------------------------------------------------------------ 等语音后匀速

    /**
     * 开始一句“匀速铺开”的台词（等语音后匀速）。
     *
     * @param payload 已带前缀与时长；时长 0 表示整句直接显示
     */
    public static boolean pushPaced(SpeechPayload payload) {
        if (payload == null || unavailable) {
            return false;
        }
        Minecraft client = Minecraft.getInstance();
        if (client.gui == null) {
            return false;
        }
        ChatComponent chat = client.gui.getChat();
        String text = payload.text() == null ? "" : payload.text().strip();
        String prefix = payload.prefix() == null ? "" : payload.prefix();
        long id = payload.id();
        try {
            if (text.isEmpty()) {
                withdraw(chat, id);
                return true;
            }
            if (current != null && current.id == id) {
                return true; // 同一句重复到达，别重头再来
            }
            withdraw(chat, id);
            int duration = Math.max(0, payload.durationMs());
            Line line = new Line(id, prefix, text, duration, System.nanoTime());
            current = line;
            if (duration == 0) {
                // 整句直接显示：不推进，等 done 撤（done 后服务端会发真消息）
                line.shown = text;
                line.finished = true;
                line.message = replace(chat, null, prefix, text);
                return true;
            }
            line.shown = text.substring(0, Math.min(1, text.length()));
            line.message = replace(chat, null, prefix, line.shown);
            return true;
        } catch (Throwable error) {
            fail(error);
            return false;
        }
    }

    /** 每个客户端 tick 推进一次匀速那行（跟随模式由包驱动，不在这里）。 */
    public static void tick() {
        Line line = current;
        if (line == null || line.finished || line.durationMs <= 0 || unavailable) {
            return;
        }
        Minecraft client = Minecraft.getInstance();
        if (client.gui == null || client.player == null) {
            return;
        }
        long elapsed = (System.nanoTime() - line.startedAt) / 1_000_000L;
        int shown = elapsed >= line.durationMs ? line.text.length()
                : SpeechTiming.visibleChars(line.text.length(), elapsed, line.durationMs);
        if (shown > line.text.length()) {
            shown = line.text.length();
        }
        if (shown <= line.shown.length()) {
            return;
        }
        ChatComponent chat = client.gui.getChat();
        try {
            line.shown = line.text.substring(0, shown);
            line.message = replace(chat, line.message, line.prefix, line.shown);
            if (shown >= line.text.length()) {
                // 铺完了：不再推进，引用留着等 done 撤掉（服务端随后发真消息）
                line.finished = true;
            }
        } catch (Throwable error) {
            fail(error);
        }
    }

    /** 断线/切维度时丢掉引用（聊天栏本身会被客户端清空）。 */
    public static void clear() {
        current = null;
    }

    // ------------------------------------------------------------------ 内部

    /**
     * 撤掉上一条、插入新的一条，只在最后重建一次显示行。
     *
     * <p>拆开做会连着重建两次（聊天记录越满越贵），而中间那一帧本来也不会被渲染。</p>
     */
    private static GuiMessage replace(ChatComponent chat, GuiMessage old,
                                      String prefix, String text) throws Exception {
        boolean changed = removeRaw(chat, old);
        GuiMessage message = create(chat, prefix, text);
        if (changed || message != null) {
            refresh(chat);
        }
        return message;
    }

    /** 只在 id 对得上时撤（迟到的 done 不能把新一句撤掉）。 */
    private static void withdraw(ChatComponent chat, long id) {
        Line line = current;
        if (line == null || line.id != id) {
            return;
        }
        current = null;
        try {
            if (removeRaw(chat, line.message)) {
                refresh(chat);
            }
        } catch (Throwable error) {
            fail(error);
        }
    }

    private static GuiMessage create(ChatComponent chat, String prefix, String text) throws Exception {
        if (text.isEmpty()) {
            return null;
        }
        Component content = Component.literal(prefix + text).withStyle(ChatFormatting.GRAY);
        Minecraft client = Minecraft.getInstance();
        GuiMessage message = new GuiMessage(client.gui.getGuiTicks(), content, null, null);
        List<GuiMessage> list = messages(chat);
        // 原版 allMessages 是**倒序**的：index 0 是最新一条（显示在最下面）。
        // 用 add(msg) 会插到末尾＝最旧＝跑到聊天记录最上面（AI 的话会一直压在玩家消息上方）。
        // 这里照抄原版 addMessageToQueue：add(0, msg)，超 100 条从末尾丢最旧的。
        list.add(0, message);
        while (list.size() > MAX_HISTORY) {
            list.remove(list.size() - 1);
        }
        if (!announced) {
            announced = true;
            LOGGER.info("AI 台词写进聊天栏（{}）",
                    chat instanceof ChatComponentAccess ? "Mixin 通道" : "反射通道");
        }
        return message;
    }

    /** 按对象身份整表找（流式期间玩家也可能发消息，不能只看第一条）。 */
    private static boolean removeRaw(ChatComponent chat, GuiMessage message) throws Exception {
        if (message == null) {
            return false;
        }
        return messages(chat).removeIf(entry -> entry == message);
    }

    private static List<GuiMessage> messages(ChatComponent chat) throws Exception {
        // Mixin 通道：注解里的名字在编译期被 remap，正式环境（intermediary）也能对上
        if (chat instanceof ChatComponentAccess access) {
            return access.mcai$allMessages();
        }
        if (allMessagesField == null) {
            Field field = ChatComponent.class.getDeclaredField("allMessages");
            field.setAccessible(true);
            allMessagesField = field;
        }
        @SuppressWarnings("unchecked")
        List<GuiMessage> list = (List<GuiMessage>) allMessagesField.get(chat);
        return list;
    }

    private static void refresh(ChatComponent chat) throws Exception {
        if (chat instanceof ChatComponentAccess access) {
            access.mcai$refreshTrimmedMessages();
            return;
        }
        if (refreshMethod == null) {
            Method method = ChatComponent.class.getDeclaredMethod("refreshTrimmedMessages");
            method.setAccessible(true);
            refreshMethod = method;
        }
        refreshMethod.invoke(chat);
    }

    private static void fail(Throwable error) {
        if (unavailable) {
            return;
        }
        unavailable = true;
        current = null;
        String message = error.getMessage();
        LOGGER.warn("聊天栏逐字插入不可用（{}: {}），改回屏幕下方字幕",
                error.getClass().getSimpleName(), message == null ? "" : message);
    }
}
