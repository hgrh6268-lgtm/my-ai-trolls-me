package cn.mcai.event;

/**
 * 世界事件的类型与说话权重。
 *
 * <p>权重只决定“先说哪件”，不决定“说不说”。两类机制配合：</p>
 * <ul>
 *   <li><b>排序</b>：权重越高，越容易被挑进提示词，也越快把 AI 的“开口欲望”顶到阈值；</li>
 *   <li><b>饥饿补偿</b>：没被说出去的事件每过一秒都会涨分（{@link #STARVE_RATE}），
 *       低权重事件迟早会超过刚说完的高权重事件，所以永远不会被饿死。</li>
 * </ul>
 */
public enum EventKind {
    /** 死亡：最值得说，权重最高。 */
    DEATH("死亡", 100),
    /** 受伤：仅次于死亡。 */
    DAMAGE("受伤", 70),
    /** 上线 / 离线。 */
    PLAYER_JOIN("上线", 50),
    PLAYER_LEAVE("离线", 45),
    /** 破坏方块：量大，权重压低，并会被合并。 */
    BLOCK_BROKEN("破坏方块", 28),
    /** 走进新群系 / 换维度：比日常状态更值得提一句。 */
    BIOME("群系", 30),
    DIMENSION("维度", 26),
    /** 附近敌对生物变多。 */
    HOSTILE("威胁", 24),
    /** 天气变化（下雨、放晴、雷暴）。 */
    WEATHER("天气", 20),
    /** 两个玩家走散了。 */
    SPLIT("走散", 18),
    /** 工具快坏了。 */
    DURABILITY("耐久", 20),
    /** 获得物品：日常但有用，权重低。 */
    ITEM_GAIN("获得物品", 22),
    /** 其他杂项。 */
    OTHER("其他", 18),
    /** 状态变化（低血、饥饿、着火、负面效果）：最低权重，但依然会被说。 */
    STATUS("状态", 12);

    /** 每条事件给“开口欲望”加多少分；死亡一条就顶满阈值。 */
    public static final double NUDGE_SCALE = 100.0;

    private final String label;
    private final int weight;

    EventKind(String label, int weight) {
        this.label = label;
        this.weight = weight;
    }

    /** 提示词里展示的中文标签。 */
    public String label() {
        return label;
    }

    public int weight() {
        return weight;
    }

    /** 一条这种事件给开口欲望加分（死亡 1.0、拾取 0.22、状态 0.12）。 */
    public double nudge() {
        return weight / NUDGE_SCALE;
    }

    public static EventKind byName(String name) {
        if (name != null) {
            for (EventKind kind : values()) {
                if (kind.name().equalsIgnoreCase(name)) {
                    return kind;
                }
            }
        }
        return OTHER;
    }
}
