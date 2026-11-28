package cn.mcai.ai;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * OpenAI 兼容接口的纯 JSON 构造/解析工具。
 *
 * <p>全部方法均为静态方法且不依赖 Minecraft，可以用普通 JUnit 或
 * {@code main} 方法直接验证请求体、响应解析与决策容错。</p>
 */
public final class AiJson {

    public static final String DECISION_TOOL_NAME = "submit_decision";

    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

    private AiJson() {
    }

    // ------------------------------------------------------------------ 请求构造

    /** 普通聊天请求体（JSON 字符串）。 */
    public static String chatRequest(String model, String system, List<AiMessage> messages, int maxTokens) {
        return chatRequest(model, system, messages, maxTokens, ThinkingLevel.MEDIUM);
    }

    public static String chatRequest(String model, String system, List<AiMessage> messages, int maxTokens,
                                     ThinkingLevel thinkingLevel) {
        return chatRequest(model, system, messages, maxTokens, thinkingLevel, false);
    }

    public static String chatRequest(String model, String system, List<AiMessage> messages, int maxTokens,
                                     ThinkingLevel thinkingLevel, boolean stream) {
        return GSON.toJson(chatRequestJson(model, system, messages, maxTokens, thinkingLevel, stream));
    }

    public static JsonObject chatRequestJson(String model, String system,
                                             List<AiMessage> messages, int maxTokens) {
        return chatRequestJson(model, system, messages, maxTokens, ThinkingLevel.MEDIUM, false);
    }

    public static JsonObject chatRequestJson(String model, String system,
                                             List<AiMessage> messages, int maxTokens,
                                             boolean stream) {
        return chatRequestJson(model, system, messages, maxTokens, ThinkingLevel.MEDIUM, stream);
    }

    public static JsonObject chatRequestJson(String model, String system,
                                             List<AiMessage> messages, int maxTokens,
                                             ThinkingLevel thinkingLevel) {
        return chatRequestJson(model, system, messages, maxTokens, thinkingLevel, false);
    }

    /**
     * 普通聊天请求体。
     *
     * @param stream true 时要求 SSE 流式返回（{@code data: {...}} 一行一片）
     */
    public static JsonObject chatRequestJson(String model, String system,
                                             List<AiMessage> messages, int maxTokens,
                                             ThinkingLevel thinkingLevel, boolean stream) {
        ThinkingLevel level = thinkingLevel == null ? ThinkingLevel.MEDIUM : thinkingLevel;
        JsonObject body = new JsonObject();
        body.addProperty("model", requireText(model, "model"));
        body.addProperty("stream", stream);
        body.addProperty("temperature", 0.8);
        body.addProperty("max_tokens", level.tokenBudget(maxTokens));
        applyThinking(body, level);

        JsonArray array = new JsonArray();
        if (hasText(system)) {
            array.add(messageNode(AiMessage.SYSTEM, system.strip()));
        }
        if (messages != null) {
            for (AiMessage message : messages) {
                if (message == null) {
                    continue;
                }
                array.add(messageNode(message.role(), message.content()));
            }
        }
        body.add("messages", array);
        return body;
    }

    /**
     * 写入思考开关。llama.cpp 使用 {@code chat_template_kwargs.enable_thinking}
     * 控制 Qwen 系列的思考模板；关闭时完全不生成思考段。
     */
    private static void applyThinking(JsonObject body, ThinkingLevel level) {
        JsonObject kwargs = new JsonObject();
        kwargs.addProperty("enable_thinking", level.thinkingEnabled());
        body.add("chat_template_kwargs", kwargs);
    }

    /** 决策请求体（JSON 字符串）：唯一工具 submit_decision + tool_choice 强制调用。 */
    public static String decisionRequest(String model, String system, String user,
                                         List<String> candidateIds, List<PlayerRef> playerRefs,
                                         int maxTokens) {
        return decisionRequest(model, system, user, candidateIds, playerRefs, maxTokens,
                ThinkingLevel.MEDIUM);
    }

    public static String decisionRequest(String model, String system, String user,
                                         List<String> candidateIds, List<PlayerRef> playerRefs,
                                         int maxTokens, ThinkingLevel thinkingLevel) {
        return GSON.toJson(decisionRequestJson(model, system, user, candidateIds, playerRefs,
                maxTokens, thinkingLevel, 1_600));
    }

    /** 同上，另可指定 token 上限（截断后重试用）。 */
    public static String decisionRequest(String model, String system, String user,
                                         List<String> candidateIds, List<PlayerRef> playerRefs,
                                         int maxTokens, ThinkingLevel thinkingLevel, int tokenCap) {
        return decisionRequest(model, system, user, candidateIds, playerRefs, maxTokens,
                thinkingLevel, tokenCap, List.of());
    }

    public static String decisionRequest(String model, String system, String user,
                                         List<String> candidateIds, List<PlayerRef> playerRefs,
                                         int maxTokens, ThinkingLevel thinkingLevel, int tokenCap,
                                         List<String> dossierIds) {
        return GSON.toJson(decisionRequestJson(model, system, user, candidateIds, playerRefs,
                maxTokens, thinkingLevel, tokenCap, dossierIds));
    }

    /** 同上，可选流式（流式时参数碎片要自己拼）。 */
    public static String decisionRequest(String model, String system, String user,
                                         List<String> candidateIds, List<PlayerRef> playerRefs,
                                         int maxTokens, ThinkingLevel thinkingLevel, int tokenCap,
                                         List<String> dossierIds, boolean stream) {
        return GSON.toJson(decisionRequestJson(model, system, user, candidateIds, playerRefs,
                maxTokens, thinkingLevel, tokenCap, dossierIds, stream));
    }

    public static JsonObject decisionRequestJson(String model, String system, String user,
                                                 List<String> candidateIds, List<PlayerRef> playerRefs,
                                                 int maxTokens) {
        return decisionRequestJson(model, system, user, candidateIds, playerRefs, maxTokens,
                ThinkingLevel.MEDIUM);
    }

    public static JsonObject decisionRequestJson(String model, String system, String user,
                                                 List<String> candidateIds, List<PlayerRef> playerRefs,
                                                 int maxTokens, ThinkingLevel thinkingLevel) {
        return decisionRequestJson(model, system, user, candidateIds, playerRefs, maxTokens,
                thinkingLevel, 1_600);
    }

    public static JsonObject decisionRequestJson(String model, String system, String user,
                                                 List<String> candidateIds, List<PlayerRef> playerRefs,
                                                 int maxTokens, ThinkingLevel thinkingLevel, int tokenCap) {
        return decisionRequestJson(model, system, user, candidateIds, playerRefs, maxTokens,
                thinkingLevel, tokenCap, List.of());
    }

    public static JsonObject decisionRequestJson(String model, String system, String user,
                                                 List<String> candidateIds, List<PlayerRef> playerRefs,
                                                 int maxTokens, ThinkingLevel thinkingLevel, int tokenCap,
                                                 List<String> dossierIds) {
        return decisionRequestJson(model, system, user, candidateIds, playerRefs, maxTokens,
                thinkingLevel, tokenCap, dossierIds, false);
    }

    /**
     * 决策请求体。
     *
     * @param stream true 时参数会以碎片形式流式返回，台词可以边生成边显示
     */
    public static JsonObject decisionRequestJson(String model, String system, String user,
                                                 List<String> candidateIds, List<PlayerRef> playerRefs,
                                                 int maxTokens, ThinkingLevel thinkingLevel, int tokenCap,
                                                 List<String> dossierIds, boolean stream) {
        ThinkingLevel level = thinkingLevel == null ? ThinkingLevel.MEDIUM : thinkingLevel;
        JsonObject body = new JsonObject();
        body.addProperty("model", requireText(model, "model"));
        body.addProperty("stream", stream);
        body.addProperty("temperature", 0.6);
        body.addProperty("max_tokens", level.tokenBudget(maxTokens, tokenCap));
        applyThinking(body, level);

        JsonArray messages = new JsonArray();
        if (hasText(system)) {
            messages.add(messageNode(AiMessage.SYSTEM, system.strip()));
        }
        messages.add(messageNode(AiMessage.USER, requireText(user, "user")));
        body.add("messages", messages);

        JsonArray tools = new JsonArray();
        tools.add(decisionToolJson(candidateIds, playerRefs, dossierIds));
        body.add("tools", tools);

        // 只暴露一个工具，用 required 强制模型必须走工具调用而不是自由文本
        body.addProperty("tool_choice", "required");
        return body;
    }

    public static JsonObject decisionToolJson(List<String> candidateIds, List<PlayerRef> playerRefs) {
        return decisionToolJson(candidateIds, playerRefs, List.of());
    }

    public static JsonObject decisionToolJson(List<String> candidateIds, List<PlayerRef> playerRefs,
                                              List<String> dossierIds) {
        JsonObject tool = new JsonObject();
        tool.addProperty("type", "function");

        JsonObject function = new JsonObject();
        function.addProperty("name", DECISION_TOOL_NAME);
        function.addProperty("description",
                "提交本轮唯一决策。必须调用本工具，不要返回普通文本。候选之外的动作一律不可执行。");
        function.add("parameters", decisionSchema(candidateIds, playerRefs, dossierIds));
        tool.add("function", function);
        return tool;
    }

    /**
     * 工具参数 JSON Schema。choiceId 用空字符串表示“无”，避免 null 类型语法
     * 在部分 llama.cpp JSON-schema→GBNF 转换器上的兼容问题。
     */
    public static JsonObject decisionSchema(List<String> candidateIds, List<PlayerRef> playerRefs) {
        return decisionSchema(candidateIds, playerRefs, List.of());
    }

    public static JsonObject decisionSchema(List<String> candidateIds, List<PlayerRef> playerRefs,
                                            List<String> dossierIds) {
        JsonObject schema = new JsonObject();
        schema.addProperty("type", "object");
        schema.addProperty("additionalProperties", false);

        JsonArray required = new JsonArray();
        required.add("mode");
        required.add("announcement");
        required.add("reason");
        schema.add("required", required);

        JsonObject properties = new JsonObject();

        // announcement 放在最前面：本地模型按 schema 顺序逐字生成 JSON，
        // 台词在最后一项时，屏幕上要等整个裁决写完才蹦字，“跟随模型流式”就白做了。
        JsonObject announcement = new JsonObject();
        announcement.addProperty("type", "string");
        announcement.addProperty("maxLength", AiDecision.MAX_ANNOUNCEMENT_LENGTH);
        announcement.addProperty("description",
                "你说出口的话，两三句以内，用真实玩家名，不要写 P 编号。开局是当众放话："
                        + "说不说目标、说不说牌、要不要他们讨好你，都由你决定；"
                        + "开口时间结束后写你对他们的回应，或宣布动手、放弃");
        properties.add("announcement", announcement);

        JsonObject mode = new JsonObject();
        mode.addProperty("type", "string");
        JsonArray modeEnum = new JsonArray();
        for (AiDecision.Mode value : AiDecision.Mode.values()) {
            modeEnum.add(value.name());
        }
        mode.add("enum", modeEnum);
        mode.addProperty("description",
                "EXECUTE=现在执行；PLEAD=只当众放话并开启/延长一轮开口时间；WAIT=本轮观望；ABANDON=彻底放弃。"
                        + "开局那一轮只放话，必须用 PLEAD；最后一轮结束后只能 EXECUTE 或 ABANDON");
        properties.add("mode", mode);

        JsonObject choiceId = new JsonObject();
        choiceId.addProperty("type", "string");
        JsonArray choiceEnum = new JsonArray();
        choiceEnum.add("");
        for (String id : distinctChoices(candidateIds)) {
            choiceEnum.add(id);
        }
        choiceId.add("enum", choiceEnum);
        choiceId.addProperty("description",
                "EXECUTE/PLEAD 必须填候选 ID；WAIT/ABANDON 必须填空字符串");
        properties.add("choiceId", choiceId);

        JsonObject targets = new JsonObject();
        targets.addProperty("type", "array");
        targets.addProperty("maxItems", AiDecision.MAX_TARGETS);
        targets.addProperty("uniqueItems", true);
        JsonObject targetItem = new JsonObject();
        targetItem.addProperty("type", "string");
        JsonArray aliasEnum = new JsonArray();
        aliasEnum.add(AiDecision.ALL);
        for (String alias : distinctAliases(playerRefs)) {
            aliasEnum.add(alias);
        }
        targetItem.add("enum", aliasEnum);
        targets.add("items", targetItem);
        targets.addProperty("description", "目标玩家的 P 编号；只有候选标明可作用全体时才填 ALL，"
                + "单人牌请只填一个 P 编号");
        properties.add("targetAliases", targets);

        JsonObject reason = new JsonObject();
        reason.addProperty("type", "string");
        reason.addProperty("maxLength", AiDecision.MAX_REASON_LENGTH);
        reason.addProperty("description",
                "给玩家看的选择理由或狠话，一到两句，会显示在抽卡结算面板上。"
                        + "EXECUTE 时必须写清为什么选它；ABANDON 时写放弃的理由。");
        properties.add("reason", reason);

        JsonObject abandon = new JsonObject();
        abandon.addProperty("type", "string");
        abandon.addProperty("maxLength", AiDecision.MAX_ABANDON_LENGTH);
        abandon.addProperty("description", "仅 ABANDON 时填写的简短理由，可填空字符串");
        properties.add("abandon", abandon);

        JsonObject dossiers = new JsonObject();
        dossiers.addProperty("type", "array");
        dossiers.addProperty("maxItems", 8);
        dossiers.addProperty("uniqueItems", true);
        JsonObject dossierItem = new JsonObject();
        dossierItem.addProperty("type", "string");
        JsonArray dossierEnum = new JsonArray();
        dossierEnum.add("");
        for (String id : dossierIds) {
            if (id != null && !id.isBlank()) {
                dossierEnum.add(id);
            }
        }
        dossierItem.add("enum", dossierEnum);
        dossiers.add("items", dossierItem);
        dossiers.addProperty("description",
                "想翻开细看的卷宗编号；不翻就填空数组。只有目录里列出的编号可用");
        properties.add("openDossiers", dossiers);

        schema.add("properties", properties);
        return schema;
    }

    private static JsonObject messageNode(String role, String content) {
        JsonObject message = new JsonObject();
        message.addProperty("role", role);
        message.addProperty("content", content == null ? "" : content);
        return message;
    }

    private static Set<String> distinctChoices(List<String> candidateIds) {
        Set<String> ids = new LinkedHashSet<>();
        if (candidateIds != null) {
            for (String id : candidateIds) {
                if (id != null && !id.isBlank()) {
                    ids.add(id.trim());
                }
            }
        }
        return ids;
    }

    private static Set<String> distinctAliases(List<PlayerRef> playerRefs) {
        Set<String> aliases = new LinkedHashSet<>();
        if (playerRefs != null) {
            for (PlayerRef ref : playerRefs) {
                if (ref != null && PlayerRef.isAlias(ref.alias())) {
                    aliases.add(ref.alias().toUpperCase(Locale.ROOT));
                }
            }
        }
        return aliases;
    }

    // ------------------------------------------------------------------ 响应解析

    public static JsonObject parseObject(String body) {
        if (!hasText(body)) {
            throw new AiException("AI 响应为空");
        }
        try {
            JsonElement element = JsonParser.parseString(body);
            if (!element.isJsonObject()) {
                throw new AiException("AI 响应不是 JSON 对象");
            }
            return element.getAsJsonObject();
        } catch (JsonParseException e) {
            throw new AiException("AI 响应不是合法 JSON", e);
        }
    }

    /** 普通聊天的文本结果。 */
    public static String chatText(String responseBody) {
        JsonObject response = parseObject(responseBody);
        checkError(response);
        JsonObject message = firstChoiceMessage(response);
        String text = firstText(message, false);
        if (text == null) {
            throw new AiException("AI 未返回文本内容");
        }
        return text;
    }

    /**
     * 解析决策响应：优先读取 submit_decision 的 tool_call 参数；
     * 如果服务端没给 tool_call，则从正文里容错提取第一个 JSON 对象。
     */
    public static AiDecision decision(String responseBody, List<String> candidateIds) {
        JsonObject response = parseObject(responseBody);
        checkError(response);
        JsonObject message = firstChoiceMessage(response);

        Optional<JsonObject> arguments = toolArgumentsFromMessage(message);
        if (arguments.isPresent()) {
            return AiDecision.parse(arguments.get()).validated(candidateIds);
        }

        String content = firstText(message, true);
        String finish = finishReason(response);
        boolean cutOff = "length".equals(finish);
        if (content == null) {
            String text = "AI 未返回决策：没有工具调用也没有正文（finish_reason=" + finish + "）";
            throw cutOff ? AiException.truncated(text, null) : new AiException(text);
        }
        AiDecision parsed;
        try {
            parsed = AiDecision.parse(extractFirstJsonObject(content));
        } catch (AiException e) {
            String text = "AI 正文中没有可用的决策 JSON（finish_reason=" + finish
                    + "，正文 " + content.length() + " 字"
                    + (cutOff ? "；模型输出被截断" : "") + "）";
            throw cutOff ? AiException.truncated(text, e) : new AiException(text, e);
        }
        return parsed.validated(candidateIds);
    }

    /** 流式普通补全的最终文本。 */
    public static String chatTextFromStream(String content, String finishReason) {
        if (!hasText(content)) {
            String text = "AI 未返回文本内容（流式，finish_reason="
                    + (finishReason == null ? "unknown" : finishReason) + "）";
            throw "length".equals(finishReason)
                    ? AiException.truncated(text, null) : new AiException(text);
        }
        return content.strip();
    }

    /**
     * 流式决策：工具参数被 {@link SseDecoder} 拼回来后，走和整段响应一样的容错解析。
     *
     * <p>解析不出来且是 {@code finish_reason=length} 时标成“截断”，让上层照旧重试一次。</p>
     */
    public static AiDecision decisionFromStream(String toolArgs, String content,
                                                String finishReason, List<String> candidateIds) {
        String finish = finishReason == null ? "unknown" : finishReason;
        boolean cutOff = "length".equals(finish);
        if (hasText(toolArgs)) {
            try {
                return AiDecision.parse(extractFirstJsonObject(toolArgs)).validated(candidateIds);
            } catch (AiException e) {
                if (hasText(content)) {
                    try {
                        return AiDecision.parse(extractFirstJsonObject(content))
                                .validated(candidateIds);
                    } catch (AiException ignored) {
                        // 正文也不行，按参数不完整处理
                    }
                }
                String text = "流式裁决参数不完整（finish_reason=" + finish + "，参数 "
                        + toolArgs.length() + " 字" + (cutOff ? "；模型输出被截断" : "") + "）";
                throw cutOff ? AiException.truncated(text, e) : new AiException(text, e);
            }
        }
        if (!hasText(content)) {
            String text = "AI 未返回决策：流里既没有工具参数也没有正文（finish_reason="
                    + finish + "）";
            throw cutOff ? AiException.truncated(text, null) : new AiException(text);
        }
        try {
            return AiDecision.parse(extractFirstJsonObject(content)).validated(candidateIds);
        } catch (AiException e) {
            String text = "流式正文里没有可用的决策 JSON（finish_reason=" + finish
                    + "，正文 " + content.length() + " 字" + (cutOff ? "；模型输出被截断" : "") + "）";
            throw cutOff ? AiException.truncated(text, e) : new AiException(text, e);
        }
    }

    /** 读取 choices[0].finish_reason，缺失时返回 unknown。 */    public static String finishReason(JsonObject response) {
        JsonElement choices = response.get("choices");
        if (choices == null || !choices.isJsonArray() || choices.getAsJsonArray().isEmpty()) {
            return "unknown";
        }
        JsonElement first = choices.getAsJsonArray().get(0);
        if (!first.isJsonObject()) {
            return "unknown";
        }
        JsonElement finish = first.getAsJsonObject().get("finish_reason");
        return finish == null || !finish.isJsonPrimitive() ? "unknown" : finish.getAsString();
    }

    public static JsonObject firstChoiceMessage(JsonObject response) {
        JsonElement choices = response.get("choices");
        if (choices == null || !choices.isJsonArray() || choices.getAsJsonArray().isEmpty()) {
            throw new AiException("AI 响应缺少 choices");
        }
        JsonElement first = choices.getAsJsonArray().get(0);
        if (first == null || !first.isJsonObject()) {
            throw new AiException("AI 响应的 choices[0] 不是对象");
        }
        JsonElement message = first.getAsJsonObject().get("message");
        if (message == null || !message.isJsonObject()) {
            throw new AiException("AI 响应缺少 message");
        }
        return message.getAsJsonObject();
    }

    /** 从完整响应中提取 submit_decision 的参数。 */
    public static Optional<JsonObject> toolArguments(String responseBody) {
        return toolArgumentsFromMessage(firstChoiceMessage(parseObject(responseBody)));
    }

    public static Optional<JsonObject> toolArgumentsFromMessage(JsonObject message) {
        if (message == null) {
            return Optional.empty();
        }
        Optional<JsonObject> fromCalls = fromToolCalls(message.get("tool_calls"));
        if (fromCalls.isPresent()) {
            return fromCalls;
        }
        JsonElement single = message.get("function_call");
        if (single != null && single.isJsonObject()) {
            return fromFunction(single.getAsJsonObject());
        }
        return Optional.empty();
    }

    private static Optional<JsonObject> fromToolCalls(JsonElement element) {
        if (element == null || !element.isJsonArray()) {
            return Optional.empty();
        }
        for (JsonElement entry : element.getAsJsonArray()) {
            if (entry == null || !entry.isJsonObject()) {
                continue;
            }
            JsonElement function = entry.getAsJsonObject().get("function");
            if (function == null || !function.isJsonObject()) {
                continue;
            }
            Optional<JsonObject> parsed = fromFunction(function.getAsJsonObject());
            if (parsed.isPresent()) {
                return parsed;
            }
        }
        return Optional.empty();
    }

    private static Optional<JsonObject> fromFunction(JsonObject function) {
        String name = optString(function, "name");
        if (name == null || !name.trim().equalsIgnoreCase(DECISION_TOOL_NAME)) {
            return Optional.empty();
        }
        JsonElement arguments = function.get("arguments");
        if (arguments == null || arguments.isJsonNull()) {
            return Optional.empty();
        }
        // 标准 OpenAI 返回字符串；部分本地服务直接返回对象，这里一并兼容
        if (arguments.isJsonObject()) {
            return Optional.of(arguments.getAsJsonObject());
        }
        if (!arguments.isJsonPrimitive()) {
            return Optional.empty();
        }
        String text = arguments.getAsString();
        if (!hasText(text)) {
            return Optional.empty();
        }
        try {
            return Optional.of(extractFirstJsonObject(text));
        } catch (AiException e) {
            return Optional.empty();
        }
    }

    /** 从可能包含废话/代码块的文本里提取第一个能解析的 JSON 对象。 */
    public static JsonObject extractFirstJsonObject(String text) {
        if (text == null || text.isBlank()) {
            throw new AiException("待解析文本为空");
        }
        String cleaned = stripCodeFences(text);
        int from = 0;
        while (true) {
            int start = cleaned.indexOf('{', from);
            if (start < 0) {
                break;
            }
            int end = matchingBrace(cleaned, start);
            if (end > start) {
                String candidate = cleaned.substring(start, end + 1);
                try {
                    JsonElement element = JsonParser.parseString(candidate);
                    if (element.isJsonObject()) {
                        return element.getAsJsonObject();
                    }
                } catch (JsonParseException ignored) {
                    // 继续尝试下一个 '{'
                }
            }
            from = start + 1;
        }
        throw new AiException("未在文本中找到合法 JSON 对象");
    }

    private static String stripCodeFences(String text) {
        String cleaned = text.trim();
        if (!cleaned.contains("```")) {
            return cleaned;
        }
        StringBuilder sb = new StringBuilder(cleaned.length());
        for (String line : cleaned.split("\\R")) {
            String trimmed = line.trim();
            if (trimmed.startsWith("```")) {
                continue;
            }
            sb.append(line).append('\n');
        }
        return sb.toString();
    }

    /** 返回与起始 '{' 配对的 '}' 下标；字符串与转义内的花括号会被忽略。 */
    private static int matchingBrace(String text, int start) {
        int depth = 0;
        boolean inString = false;
        boolean escaped = false;
        for (int i = start; i < text.length(); i++) {
            char c = text.charAt(i);
            if (inString) {
                if (escaped) {
                    escaped = false;
                } else if (c == '\\') {
                    escaped = true;
                } else if (c == '"') {
                    inString = false;
                }
                continue;
            }
            if (c == '"') {
                inString = true;
            } else if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        return -1;
    }

    private static void checkError(JsonObject response) {
        JsonElement error = response.get("error");
        if (error == null || error.isJsonNull()) {
            return;
        }
        String message = null;
        if (error.isJsonObject()) {
            message = optString(error.getAsJsonObject(), "message");
        } else if (error.isJsonPrimitive()) {
            message = error.getAsString();
        }
        throw new AiException("AI 服务返回错误: " + truncate(message, 160));
    }

    private static String firstText(JsonObject message, boolean allowReasoning) {
        String content = optString(message, "content");
        if (!hasText(content) && allowReasoning) {
            content = optString(message, "reasoning_content");
        }
        return hasText(content) ? content.strip() : null;
    }

    private static String optString(JsonObject o, String key) {
        JsonElement e = o.get(key);
        if (e == null || e.isJsonNull() || !e.isJsonPrimitive()) {
            return null;
        }
        return e.getAsString();
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private static String requireText(String value, String name) {
        if (!hasText(value)) {
            throw new IllegalArgumentException(name + " 不能为空");
        }
        return value.trim();
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return "未知错误";
        }
        String trimmed = value.trim();
        return trimmed.length() <= max ? trimmed : trimmed.substring(0, max) + "…";
    }
}
