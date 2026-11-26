package cn.mcai.network;

import net.minecraft.network.FriendlyByteBuf;

/** 抽卡面板上的一张卡。 */
public record RevealCard(String id, String title, String description, String alignment, String targetMode) {
    public static final int MAX_ID = 64;
    public static final int MAX_TITLE = 64;
    public static final int MAX_DESCRIPTION = 220;
    public static final int MAX_ALIGNMENT = 16;
    public static final int MAX_TARGET_MODE = 24;

    public void write(FriendlyByteBuf buffer) {
        buffer.writeUtf(id == null ? "" : id, MAX_ID);
        buffer.writeUtf(title == null ? "" : title, MAX_TITLE);
        buffer.writeUtf(description == null ? "" : description, MAX_DESCRIPTION);
        buffer.writeUtf(alignment == null ? "neutral" : alignment, MAX_ALIGNMENT);
        buffer.writeUtf(targetMode == null ? "SINGLE" : targetMode, MAX_TARGET_MODE);
    }

    public static RevealCard read(FriendlyByteBuf buffer) {
        return new RevealCard(
                buffer.readUtf(MAX_ID),
                buffer.readUtf(MAX_TITLE),
                buffer.readUtf(MAX_DESCRIPTION),
                buffer.readUtf(MAX_ALIGNMENT),
                buffer.readUtf(MAX_TARGET_MODE)
        );
    }

    public boolean good() {
        return "good".equalsIgnoreCase(alignment);
    }

    public boolean bad() {
        return "bad".equalsIgnoreCase(alignment);
    }

    public String targetLabel() {
        return switch (targetMode == null ? "" : targetMode.toUpperCase(java.util.Locale.ROOT)) {
            case "ALL" -> "全体";
            case "SINGLE_OR_ALL" -> "单体/全体";
            default -> "单体";
        };
    }
}
