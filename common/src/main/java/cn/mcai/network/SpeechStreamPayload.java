package cn.mcai.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * 服务端 → 客户端：跟随模型流式的台词快照。
 *
 * <p>和 {@link SpeechPayload} 的区别：那个是“给你全文 + 时长，你自己按节奏铺”；
 * 这个是“模型现在写到这儿了，你照着显示”——节奏由模型决定，客户端不算时间。</p>
 *
 * <p>每次发的都是**到此刻为止的全文**而不是增量：丢一片、重发一次都不会错位，
 * 中途想清屏就发一个空串。</p>
 *
 * @param id     这句话的序号（同一 id 的后续快照会原地替换，不排队）
 * @param prefix 聊天栏前缀（“【界灵】”），逐字插进聊天栏时要和最终那条对齐
 * @param text   到此刻为止已经生成、且已清洗的全文；空串表示“把屏幕上这句清掉”
 * @param done   模型这句写完了（下一条就是真正的聊天消息，客户端该把自己那条撤掉）
 */
public record SpeechStreamPayload(long id, String prefix, String text, boolean done)
        implements CustomPacketPayload {

    public static final int MAX_TEXT = 400;
    public static final int MAX_PREFIX = 32;

    public static final Type<SpeechStreamPayload> TYPE =
            new Type<>(McAiNetworking.id("speech_stream"));
    public static final StreamCodec<FriendlyByteBuf, SpeechStreamPayload> STREAM_CODEC =
            StreamCodec.of(
                    (buffer, payload) -> {
                        buffer.writeVarLong(payload.id());
                        buffer.writeUtf(payload.prefix() == null ? "" : payload.prefix(), MAX_PREFIX);
                        buffer.writeUtf(payload.text() == null ? "" : payload.text(), MAX_TEXT);
                        buffer.writeBoolean(payload.done());
                    },
                    buffer -> new SpeechStreamPayload(
                            buffer.readVarLong(),
                            buffer.readUtf(MAX_PREFIX),
                            buffer.readUtf(MAX_TEXT),
                            buffer.readBoolean())
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
