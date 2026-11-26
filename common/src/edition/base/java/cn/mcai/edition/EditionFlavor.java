package cn.mcai.edition;

/**
 * 版本差异开关（基础版 / 公开发布版）。
 *
 * <p>和 {@code src/edition/personal} 下的同名类二选一编译。基础版一切从零开始：
 * 音色目录默认空字符串，所以启动时不扫任何目录；玩家在面板里自己填一个目录并点扫描，
 * 之后才会扫描并列出音色。这样 JAR 里不带任何人的路径或角色名，功能却没被砍掉。</p>
 *
 * <p>想恢复音色库就改用 {@code -Pedition=personal} 构建，不要在这里加个人路径。</p>
 */
public final class EditionFlavor {
    public static final String ID = "base";

    private EditionFlavor() {
    }

    /** 基础版不预设任何音色名（不出现别人的角色名）。 */
    public static String defaultVoiceName() {
        return "";
    }

    /** 基础版永远返回空串：没设置目录就不扫任何东西。 */
    public static String defaultVoiceRoot() {
        return "";
    }

    /**
     * 基础版在玩家自己填目录并扫描出音色之前，界面上**不出现“音色”选择**。
     *
     * <p>不是把名字藏起来就完了：配置文件里如果还留着别的版本写进去的
     * 音色名/路径，加载时也会一并清掉（见 McAiConfig 的 edition 标记迁移）。</p>
     */
    public static boolean hideVoiceUntilScan() {
        return true;
    }
}
