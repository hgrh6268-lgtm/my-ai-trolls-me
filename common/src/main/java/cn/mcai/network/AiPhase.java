package cn.mcai.network;

/** AI 当前所处阶段，用于面板与 HUD 状态显示。 */
public enum AiPhase {
    IDLE("空闲"),
    READING("读取中"),
    THINKING("思考中"),
    WRITING("写作中"),
    SPEAKING("配音中"),
    TESTING("测试中"),
    ERROR("出错");

    private final String label;

    AiPhase(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
