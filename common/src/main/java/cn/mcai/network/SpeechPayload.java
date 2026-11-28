package cn.mcai.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * 服务端 → 客户端：让这句台词在屏幕上“一个字一个字”铺开。
 *
 * <p>聊天栏那一行会等服务端算好的时长走完再补发，否则聊天 HUD 立刻露出全文，
 * 屏幕上的逐字动画就白做了。</p>
 *
 * @param id         这句话的序号，客户端用来排队（同一时间只铺一句）
 * @param prefix     聊天栏前缀（“【界灵】”）
 * @param text       要铺的全文（已清洗过）
 * @param durationMs 计划铺多久：有语音时是音频时长，没有时按字速算；0 = 整句直接显示
 * @param cps        字/秒（只用于显示“大概多快”，真正节奏看 durationMs）
 */
public record SpeechPayload(long id, String prefix, String text, int durationMs, int cps)
        implements CustomPacketPayload {

    public static final int MAX_TEXT = 400;
    public static final int MAX_PREFIX = 32;

    public static final Type<SpeechPayload> TYPE = new Type<>(McAiNetworking.id("speech"));
    public static final StreamCodec<FriendlyByteBuf, SpeechPayload> STREAM_CODEC = StreamCodec.of(
            (buffer, payload) -> {
                buffer.writeVarLong(payload.id());
                buffer.writeUtf(payload.prefix() == null ? "" : payload.prefix(), MAX_PREFIX);
                buffer.writeUtf(payload.text() == null ? "" : payload.text(), MAX_TEXT);
                buffer.writeVarInt(payload.durationMs());
                buffer.writeVarInt(payload.cps());
            },
            buffer -> new SpeechPayload(
                    buffer.readVarLong(),
                    buffer.readUtf(MAX_PREFIX),
                    buffer.readUtf(MAX_TEXT),
                    buffer.readVarInt(),
                    buffer.readVarInt())
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
