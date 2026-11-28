package cn.mcai.ai;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonParseException;

/**
 * OpenAI SSE 流（{@code stream:true}）的逐行解码器。
 *
 * <p>只做一件事：把一行一行的事件拼回“正文”和“工具调用参数”。所有方法都是纯 Java，
 * 不碰网络和 Minecraft，方便用假的 SSE 文本直接测。</p>
 *
 * <p>兼容三种服务端行为：</p>
 * <ul>
 *   <li>标准 SSE：每行 {@code data: {...}}，最后一行 {@code data: [DONE]}；</li>
 *   <li>一次性返回整段 JSON（有些网关会无视 {@code stream:true}）；</li>
 *   <li>{"error": ...} 错误体。</li>
 * </ul>
 *
 * <p>思考内容（{@code reasoning_content}）故意不收：它不该出现在屏幕上。</p>
 */
public final class SseDecoder {

    private final StringBuilder content = new StringBuilder();
    private final StringBuilder toolArgs = new StringBuilder();
    private String finishReason;
    private boolean done;
    private int chunks;

    /** 喂一行原始文本（来自响应体 {@code BufferedReader.readLine()}）。 */
    public void accept(String rawLine) {
        if (rawLine == null) {
            return;
        }
        String line = rawLine.strip();
        if (line.isEmpty() || line.startsWith(":")) {
            return;
        }
        if (line.startsWith("data:")) {
            String payload = line.substring(5).strip();
            if (payload.equals("[DONE]")) {
                done = true;
                return;
            }
            if (payload.isEmpty()) {
                return;
            }
            acceptJson(payload, true);
            return;
        }
        // 有的服务端直接回整段 JSON，没有 data: 前缀
        if (line.startsWith("{")) {
            acceptJson(line, false);
        }
    }

    private void acceptJson(String json, boolean streamed) {
        JsonObject object;
        try {
            JsonElement element = JsonParser.parseString(json);
            if (!element.isJsonObject()) {
                return;
            }
            object = element.getAsJsonObject();
        } catch (JsonParseException e) {
            // 半行/坏行不该让整条流失败：跳过，等后面的完整事件
            return;
        }
        JsonElement error = object.get("error");
        if (error != null && !error.isJsonNull()) {
            throw new AiException("AI 服务返回错误: " + errorText(error));
        }
        JsonElement choices = object.get("choices");
        if (choices == null || !choices.isJsonArray() || choices.getAsJsonArray().isEmpty()) {
            return;
        }
        JsonElement first = choices.getAsJsonArray().get(0);
        if (first == null || !first.isJsonObject()) {
            return;
        }
        JsonObject choice = first.getAsJsonObject();
        chunks++;
        String finish = optString(choice, "finish_reason");
        if (finish != null && !finish.isBlank()) {
            finishReason = finish;
        }
        JsonElement message = choice.get("message");
        if (message != null && message.isJsonObject()) {
            // 非流式整段返回
            JsonObject body = message.getAsJsonObject();
            appendIfAny(content, optString(body, "content"));
            appendToolCalls(body.get("tool_calls"));
            JsonElement functionCall = body.get("function_call");
            if (functionCall != null && functionCall.isJsonObject()) {
                appendIfAny(toolArgs, optString(functionCall.getAsJsonObject(), "arguments"));
            }
            return;
        }
        JsonElement deltaElement = choice.get("delta");
        if (deltaElement == null || !deltaElement.isJsonObject()) {
            return;
        }
        JsonObject delta = deltaElement.getAsJsonObject();
        appendIfAny(content, optString(delta, "content"));
        appendToolCalls(delta.get("tool_calls"));
        JsonElement functionCall = delta.get("function_call");
        if (functionCall != null && functionCall.isJsonObject()) {
            appendIfAny(toolArgs, optString(functionCall.getAsJsonObject(), "arguments"));
        }
        if (!streamed) {
            done = true;
        }
    }

    private void appendToolCalls(JsonElement element) {
        if (element == null || !element.isJsonArray()) {
            return;
        }
        JsonArray array = element.getAsJsonArray();
        for (JsonElement entry : array) {
            if (entry == null || !entry.isJsonObject()) {
                continue;
            }
            JsonElement function = entry.getAsJsonObject().get("function");
            if (function == null || !function.isJsonObject()) {
                continue;
            }
            appendIfAny(toolArgs, optString(function.getAsJsonObject(), "arguments"));
        }
    }

    private static void appendIfAny(StringBuilder target, String chunk) {
        if (chunk != null && !chunk.isEmpty()) {
            target.append(chunk);
        }
    }

    private static String errorText(JsonElement error) {
        if (error.isJsonObject()) {
            String message = optString(error.getAsJsonObject(), "message");
            return message == null ? "未知错误" : message;
        }
        return error.isJsonPrimitive() ? error.getAsString() : "未知错误";
    }

    private static String optString(JsonObject object, String key) {
        JsonElement value = object.get(key);
        if (value == null || value.isJsonNull() || !value.isJsonPrimitive()) {
            return null;
        }
        return value.getAsString();
    }

    /** 到目前为止的正文（普通补全用）。 */
    public String content() {
        return content.toString();
    }

    /** 到目前为止累积的工具调用参数字符串（裁决用）。 */
    public String toolArgs() {
        return toolArgs.toString();
    }

    public String finishReason() {
        return finishReason == null ? "unknown" : finishReason;
    }

    public boolean done() {
        return done;
    }

    /** 收到过多少个 choices 片段（判断服务端到底有没有在流）。 */
    public int chunks() {
        return chunks;
    }
}
