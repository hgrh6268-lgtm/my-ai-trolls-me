package cn.mcai.platform;

/**
 * 静态持有当前加载器的 {@link Platform} 实现。
 *
 * <p>入口类在启动时调用 {@link #install(Platform)}；在此之前调用 {@link #get()}
 * 会抛异常，调用方要先用 {@link #ready()} 判断。</p>
 */
public final class McAiPlatform {
    private static volatile Platform platform;

    private McAiPlatform() {
    }

    public static void install(Platform implementation) {
        platform = implementation;
    }

    public static boolean ready() {
        return platform != null;
    }

    public static Platform get() {
        Platform current = platform;
        if (current == null) {
            throw new IllegalStateException("平台还没初始化：入口类要先调用 McAiPlatform.install()");
        }
        return current;
    }
}
