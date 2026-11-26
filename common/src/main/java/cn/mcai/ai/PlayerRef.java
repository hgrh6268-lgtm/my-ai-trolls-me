package cn.mcai.ai;

import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * 发给模型时使用的玩家匿名引用，例如 {@code P1}。
 *
 * <p>真实昵称只用于本地展示和日志占位，模型侧只看到 {@code P} 编号，
 * 减少隐私外泄和提示词注入面。</p>
 */
public record PlayerRef(String alias, String name) {

    private static final Pattern ALIAS_PATTERN = Pattern.compile("^P\\d{1,3}$");

    public PlayerRef {
        alias = requireValidAlias(alias);
        String trimmed = name == null ? "" : name.trim();
        name = trimmed.isEmpty() ? alias : trimmed;
    }

    /** index 从 1 开始，生成 P1、P2…… */
    public static PlayerRef of(int index, String name) {
        if (index < 1) {
            throw new IllegalArgumentException("玩家编号从 1 开始");
        }
        return new PlayerRef("P" + index, name);
    }

    public static String requireValidAlias(String raw) {
        Objects.requireNonNull(raw, "alias");
        String value = raw.trim().toUpperCase(Locale.ROOT);
        if (!ALIAS_PATTERN.matcher(value).matches()) {
            throw new IllegalArgumentException("玩家别名必须是 P 加数字: " + raw);
        }
        return value;
    }

    public static boolean isAlias(String raw) {
        return raw != null && ALIAS_PATTERN.matcher(raw.trim().toUpperCase(Locale.ROOT)).matches();
    }

    /** 返回 P 编号中的数字，无法解析时返回 -1。 */
    public int number() {
        try {
            return Integer.parseInt(alias.substring(1));
        } catch (RuntimeException e) {
            return -1;
        }
    }

    /** 展示用名称，没有昵称时返回别名。 */
    public String displayName() {
        return name;
    }

    public Optional<String> realName() {
        return name.equals(alias) ? Optional.empty() : Optional.of(name);
    }
}
