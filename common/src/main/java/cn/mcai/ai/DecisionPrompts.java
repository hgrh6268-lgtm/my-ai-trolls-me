package cn.mcai.ai;

/**
 * 裁决提示词里的“当前阶段”段落。
 *
 * <p>单独拎出来是因为它和状态机必须对得上：求情轮数为 0 时如果没有分支，
 * 提示词仍然要求模型返回 PLEAD，而这一轮根本没有开口环节——以前那轮就被系统取消了。
 * 抽成纯字符串方法，方便无头断言（不依赖任何 Minecraft 类型）。</p>
 */
public final class DecisionPrompts {

    private DecisionPrompts() {
    }

    /**
     * @param initial    是否是摊牌后的第一次裁决
     * @param maxRounds  求情轮数上限，0 = 没有开口环节
     * @param pleaSeconds 每轮开口时间
     * @param round      当前轮次（仅 non-initial 用）
     * @param finalRound 是否已到最后一轮
     */
    public static String stageText(boolean initial, int maxRounds, int pleaSeconds,
                                   int round, boolean finalRound) {
        if (initial) {
            if (maxRounds <= 0) {
                return "当前阶段：牌已摊开，而且这一轮**没有开口/求情环节**——你现在的决定就是最终结果。\n"
                        + "- mode 只能填 EXECUTE 或 ABANDON，不能填 PLEAD 或 WAIT。\n"
                        + "- EXECUTE 必须给出候选内的 choiceId，targetAliases 填你要动的对象"
                        + "（targetMode=ALL 的牌对所有人生效）。\n"
                        + "- ABANDON 就把 reason 写清楚为什么收手。\n"
                        + "- announcement 是你现在当众说的那句话，一两句、第一人称；"
                        + "reason 会显示在结算面板上。\n"
                        + "- 说完就执行，没有人在等你给机会。\n";
            }
            return "当前阶段：牌已摊开，玩家还没说话。这一轮**只放话，不动手**。\n"
                    + "- mode 必须填 PLEAD。\n"
                    + "- choiceId 填你打算用的候选；targetAliases 填你打算动的对象。"
                    + "这只是你心里的打算，说不说出去由你定。\n"
                    + "- announcement 是你当众说的话，一两句、用第一人称：可以亮出要对谁用哪张牌，"
                    + "也可以只透露一点、甚至完全藏着吊胃口；可以叫他们讨好你、解释、求饶，"
                    + "也可以只是放个话，全看你的性格。玩家名字要写真实名字，不要出现 P1 这种代号。\n"
                    + "- reason 写你为什么挑这张牌和这个人，一句话，执行时才会显示在结算面板上。\n"
                    + "- 放话之后玩家有 " + pleaSeconds
                    + " 秒开口的时间；时间一到你才决定动不动手。本轮不会执行。\n"
                    + "- 这不是最终决定：之后你还能换牌、换目标或放弃，"
                    + "所以不要在候选之间来回比较，想清楚就提交。\n";
        }
        StringBuilder builder = new StringBuilder();
        builder.append("当前阶段：第 ").append(round).append("/")
                .append(maxRounds).append(" 轮开口时间的倒计时结束。");
        if (finalRound) {
            builder.append("现在必须定下来：EXECUTE 立刻动手（可以换牌或换目标），或 ABANDON 就此作罢。\n");
        } else {
            builder.append("现在由你决定：EXECUTE 立刻动手；PLEAD 再给他们一轮（也可以顺手换牌或换目标）；")
                    .append("ABANDON 就此作罢。\n")
                    .append("如果你觉得他们说得动你，就再给一轮；如果他们只是在喊口号，动手也行。\n");
        }
        builder.append("- announcement 是你此刻对他们说的话：可以是回应他们刚才说的、嘲讽，或者宣布动手或放弃。")
                .append("两三句以内，用第一人称。\n");
        return builder.toString();
    }
}
