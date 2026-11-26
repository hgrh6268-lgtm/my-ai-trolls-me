package cn.mcai.ai;

/**
 * AI 网关抛出的明确异常。消息中不包含聊天正文或玩家隐私内容。
 */
public class AiException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** HTTP 状态码；非 HTTP 错误为 -1。 */
    private final int statusCode;

    public AiException(String message) {
        this(message, null, -1);
    }

    public AiException(String message, Throwable cause) {
        this(message, cause, -1);
    }

    public AiException(int statusCode, String message) {
        this(message, null, statusCode);
    }

    public AiException(int statusCode, String message, Throwable cause) {
        this(message, cause, statusCode);
    }

    /** 模型输出在提交决定之前就被 token 上限截断；这种失败值得带着提醒重试一次。 */
    private final boolean truncated;

    private AiException(String message, Throwable cause, int statusCode, boolean truncated) {
        super(message, cause);
        this.statusCode = statusCode;
        this.truncated = truncated;
    }

    private AiException(String message, Throwable cause, int statusCode) {
        this(message, cause, statusCode, false);
    }

    public static AiException truncated(String message, Throwable cause) {
        return new AiException(message, cause, -1, true);
    }

    public boolean isTruncated() {
        return truncated;
    }

    public int statusCode() {
        return statusCode;
    }

    public boolean isHttpError() {
        return statusCode > 0;
    }
}
