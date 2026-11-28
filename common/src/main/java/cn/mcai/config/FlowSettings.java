package cn.mcai.config;

import cn.mcai.ai.SpeechTiming;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * 一轮裁决里「世界要不要停」的三个开关。
 *
 * <p>以前是整轮一冻到底：摊牌冻、思考冻、求情也冻。真正难受的是思考那 5–15 秒
 * （人只能在原地干等），而摊牌那段玩家本来就卡在抽卡界面里，冻不冻他都动不了，
 * 那一项只影响“世界跑不跑”。所以拆成三个独立开关，按阶段冻/解。</p>
 *
 * <p>默认值：摊牌不冻（人在界面里，冻了只是让苦力怕不动）、思考不冻（让玩家能干点别的）、
 * 求情照旧冻（这段时间就是要人说话，别让人跑掉）。</p>
 */
public record FlowSettings(
        boolean freezeOnRoll,
        boolean freezeOnThinking,
        boolean freezeOnPlead,
        boolean freezeTimer,
        OutputMode outputMode,
        int revealCps
) {

    public static FlowSettings defaults() {
        return new FlowSettings(false, false, true, true, OutputMode.STREAM,
                SpeechTiming.DEFAULT_CPS);
    }

    public FlowSettings withFreeze(boolean roll, boolean thinking, boolean plead) {
        return new FlowSettings(roll, thinking, plead, freezeTimer, outputMode, revealCps);
    }

    /** 全冻：等价于 0.11.2 的老行为，给“还是想要原来那样”的人留一条路。 */
    public FlowSettings allFrozen() {
        return new FlowSettings(true, true, true, freezeTimer, outputMode, revealCps);
    }

    /** 台词是不是要“铺开”（而不是整句蹦出来）。 */
    public boolean typing() {
        return outputMode != OutputMode.OFF;
    }

    /** 台词要不要跟着模型吐字的节奏走（真流式，不等语音）。 */
    public boolean streaming() {
        return outputMode == OutputMode.STREAM;
    }

    /** 台词要不要等语音、再按音频时长匀速铺开。 */
    public boolean voiceSynced() {
        return outputMode == OutputMode.VOICE_SYNC;
    }

    public static FlowSettings fromJson(JsonElement element) {
        FlowSettings d = defaults();
        if (element == null || !element.isJsonObject()) {
            return d;
        }
        JsonObject o = element.getAsJsonObject();
        return new FlowSettings(
                readBoolean(o, "freezeOnRoll", d.freezeOnRoll()),
                readBoolean(o, "freezeOnThinking", d.freezeOnThinking()),
                readBoolean(o, "freezeOnPlead", d.freezeOnPlead()),
                readBoolean(o, "freezeTimer", d.freezeTimer()),
                OutputMode.fromName(optString(o, "outputMode")),
                SpeechTiming.clampCps(optInt(o, "revealCps", d.revealCps())));
    }

    public JsonObject toJson() {
        JsonObject o = new JsonObject();
        o.addProperty("freezeOnRoll", freezeOnRoll);
        o.addProperty("freezeOnThinking", freezeOnThinking);
        o.addProperty("freezeOnPlead", freezeOnPlead);
        o.addProperty("freezeTimer", freezeTimer);
        o.addProperty("outputMode", outputMode.name());
        o.addProperty("revealCps", revealCps);
        return o;
    }

    /** 聊天/状态行里的一句人话：现在这一轮到底停不停。 */
    public String freezeSummary() {
        if (freezeOnRoll && freezeOnThinking && freezeOnPlead) {
            return "整轮冻结";
        }
        if (!freezeOnRoll && !freezeOnThinking && !freezeOnPlead) {
            return "世界照常运转";
        }
        StringBuilder builder = new StringBuilder();
        builder.append(freezeOnRoll ? "摊牌冻结" : "摊牌照常");
        builder.append("｜").append(freezeOnThinking ? "思考冻结" : "思考照常");
        builder.append("｜").append(freezeOnPlead ? "求情冻结" : "求情照常");
        return builder.toString();
    }

    private static String optString(JsonObject o, String key) {
        JsonElement value = o.get(key);
        return value == null || !value.isJsonPrimitive() ? null : value.getAsString();
    }

    private static int optInt(JsonObject o, String key, int fallback) {
        JsonElement value = o.get(key);
        if (value == null || !value.isJsonPrimitive()
                || !value.getAsJsonPrimitive().isNumber()) {
            return fallback;
        }
        try {
            return value.getAsInt();
        } catch (RuntimeException exception) {
            return fallback;
        }
    }

    private static boolean readBoolean(JsonObject o, String key, boolean fallback) {
        JsonElement value = o.get(key);
        if (value == null || !value.isJsonPrimitive()
                || !value.getAsJsonPrimitive().isBoolean()) {
            return fallback;
        }
        return value.getAsBoolean();
    }
}
