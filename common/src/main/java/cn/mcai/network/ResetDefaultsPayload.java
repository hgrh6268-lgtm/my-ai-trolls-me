package cn.mcai.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * 客户端 → 服务端：把某一页的参数恢复成出厂值。
 *
 * <p>以前只有 {@code reset_pace} 一个包，只认「裁决」页，所以面板上那句
 * “恢复默认参数”在模型页、语音页都看不见。现在带上页码/栏目，
 * 底部同一个按钮在每一页都能用，各自只重置自己那一摊：</p>
 *
 * <ul>
 *   <li>{@link #MODEL}：接口地址、模型名、预设、思考等级、AI 开关（密钥与人设不动）；</li>
 *   <li>{@link #PACE}：抽牌间隔、开口时间、轮数、抽牌数、发言间隔、超时、token 上限；</li>
 *   <li>{@link #VOICE}：语音开关、接口、模型名/音色、音量（密钥、已扫描的音色和目录不动）；</li>
 *   <li>{@link #FLOW}：摊牌 / 思考 / 求情三个阶段的冻结开关（见 {@code FlowSettings}）。</li>
 * </ul>
 *
 * <p>人物设定页没有“参数”，那一页的按钮在客户端直接把编辑框换回出厂人设，
 * 不发这个包（不点保存就不会落盘）。</p>
 */
public record ResetDefaultsPayload(String section) implements CustomPacketPayload {
    public static final String MODEL = "model";
    public static final String PACE = "pace";
    public static final String VOICE = "voice";
    public static final String FLOW = "flow";
    public static final int MAX_SECTION = 16;

    public static final Type<ResetDefaultsPayload> TYPE =
            new Type<>(McAiNetworking.id("reset_defaults"));
    public static final StreamCodec<FriendlyByteBuf, ResetDefaultsPayload> STREAM_CODEC =
            StreamCodec.of(
                    (buffer, payload) -> buffer.writeUtf(
                            payload.section() == null ? "" : payload.section(), MAX_SECTION),
                    buffer -> new ResetDefaultsPayload(buffer.readUtf(MAX_SECTION))
            );

    public ResetDefaultsPayload {
        section = section == null ? "" : section.strip().toLowerCase(java.util.Locale.ROOT);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
