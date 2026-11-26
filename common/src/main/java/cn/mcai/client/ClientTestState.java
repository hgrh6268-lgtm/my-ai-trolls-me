package cn.mcai.client;

import cn.mcai.network.TestResultPayload;

/** 面板测试连接的结果，保存最近一次，供界面渲染。 */
public final class ClientTestState {
    private static volatile boolean pending;
    private static volatile boolean hasResult;
    private static volatile boolean ok;
    private static volatile String message = "";
    private static volatile long latencyMs;
    private static volatile long updatedAt;
    private static volatile long startedAt;

    private ClientTestState() {
    }

    public static void begin() {
        pending = true;
        hasResult = false;
        message = "正在测试…";
        startedAt = System.nanoTime();
    }

    public static void apply(TestResultPayload payload) {
        pending = false;
        hasResult = true;
        ok = payload.ok();
        message = payload.message() == null ? "" : payload.message();
        latencyMs = payload.latencyMs();
        updatedAt = System.nanoTime();
    }

    public static boolean pending() {
        if (pending && System.nanoTime() - startedAt > 25_000_000_000L) {
            pending = false;
            hasResult = true;
            ok = false;
            message = "测试超时：服务端没有回应，请检查存档是否装有本模组。";
            latencyMs = 0L;
            updatedAt = System.nanoTime();
        }
        return pending;
    }

    public static boolean hasResult() {
        return hasResult;
    }

    public static boolean ok() {
        return ok;
    }

    public static String message() {
        return message;
    }

    public static long latencyMs() {
        return latencyMs;
    }

    public static long updatedAt() {
        return updatedAt;
    }

    public static void clear() {
        pending = false;
        hasResult = false;
        message = "";
        latencyMs = 0L;
        updatedAt = 0L;
        startedAt = 0L;
    }
}
