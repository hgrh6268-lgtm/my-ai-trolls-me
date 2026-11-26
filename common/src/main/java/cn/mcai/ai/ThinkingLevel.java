package cn.mcai.ai;

import java.util.Locale;

/**
 * AI 的思考等级。关闭时会向模型显式传 {@code enable_thinking=false}，
 * 其余等级仍然开启思考，只是用提示词约束推演深度，并放宽 token 预算。
 */
public enum ThinkingLevel {
    OFF("关闭", "裁决时不做内部推演，直接给结果，最快", 0),
    LOW("低", "裁决只快速权衡一次，不写长篇推演", 1),
    MEDIUM("中", "裁决权衡候选动作与玩家处境，默认", 2),
    HIGH("高", "裁决仔细推演每个候选的连锁后果，最慢", 3);

    private final String label;
    private final String description;
    private final int depth;

    ThinkingLevel(String label, String description, int depth) {
        this.label = label;
        this.description = description;
        this.depth = depth;
    }

    public String label() {
        return label;
    }

    public String description() {
        return description;
    }

    public int depth() {
        return depth;
    }

    public boolean thinkingEnabled() {
        return this != OFF;
    }

    /**
     * 追加到系统提示词末尾的思考约束。
     *
     * <p>只说“简短”小模型不会听：它会在思考里套“分析—决策—再优化”的模板，把候选重列一遍，
     * 到 token 上限还没提交。所以这里直接规定思考的行数和每行写什么。</p>
     */
    public String instruction() {
        return switch (this) {
            case OFF -> "思考等级：关闭。不要在正文里写任何思考、分析或推理过程，直接给出最终结果。";
            case LOW -> "思考等级：低。思考最多写两行：第一行定 mode，第二行定牌和目标；"
                    + "写完立刻调用 submit_decision。";
            case MEDIUM -> "思考等级：中。思考最多写四行：前两行权衡玩家处境和候选，第三行定 mode，"
                    + "第四行定牌和目标；写完立刻调用 submit_decision。"
                    + "不要分步骤分析，不要重新列候选清单，不要写完又回头改。";
            case HIGH -> "思考等级：高。可以先给每个候选写一行后果点评，再定 mode、牌和目标，"
                    + "总共十行以内；写完立刻调用 submit_decision，不要写完又回头改。";
        };
    }

    /**
     * 开启思考会消耗大量 token，因此按等级放宽裁决预算。
     *
     * <p>推理段会先吃掉几百 token，若总预算太小，工具调用会被截断，
     * 表现为“模型返回了正文但没有 submit_decision”。所以每个等级都有下限：
     * 关闭 280、低 700、中 1000、高 1400，上限 1600（9B 约 50 token/s，
     * 1600 token 仍在 45 秒超时之内）。</p>
     */
    public int tokenBudget(int base) {
        return tokenBudget(base, 1_600);
    }

    /** 同上，但上限可调：截断后的重试需要更大的预算（上限 2_200，9B 约 40 秒）。 */
    public int tokenBudget(int base, int cap) {
        int floor = switch (this) {
            case OFF -> 280;
            case LOW -> 700;
            case MEDIUM -> 1_000;
            case HIGH -> 1_400;
        };
        int extra = switch (this) {
            case OFF -> 0;
            case LOW -> 320;
            case MEDIUM -> 520;
            case HIGH -> 820;
        };
        return Math.min(cap, Math.max(floor, Math.max(16, base) + extra));
    }

    public static ThinkingLevel fromOrdinal(int ordinal) {
        ThinkingLevel[] values = values();
        if (ordinal < 0 || ordinal >= values.length) {
            return MEDIUM;
        }
        return values[ordinal];
    }

    public static ThinkingLevel fromName(String name) {
        if (name == null || name.isBlank()) {
            return MEDIUM;
        }
        String key = name.trim().toUpperCase(Locale.ROOT);
        for (ThinkingLevel level : values()) {
            if (level.name().equals(key)) {
                return level;
            }
        }
        return MEDIUM;
    }

    public static String[] labels() {
        ThinkingLevel[] values = values();
        String[] labels = new String[values.length];
        for (int i = 0; i < values.length; i++) {
            labels[i] = values[i].label;
        }
        return labels;
    }
}
