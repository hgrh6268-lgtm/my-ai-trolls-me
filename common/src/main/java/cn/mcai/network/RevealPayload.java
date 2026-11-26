package cn.mcai.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import java.util.ArrayList;
import java.util.List;

/**
 * 全屏抽卡动画的数据。ROLL 阶段带五个候选；RESULT 阶段再带 AI 选中的 id 与理由。
 */
public record RevealPayload(RevealPhase phase, List<RevealCard> cards, String chosenId, String reason)
        implements CustomPacketPayload {
    public static final int MAX_CARDS = 8;
    public static final int MAX_CHOSEN = 64;
    public static final int MAX_REASON = 240;

    public static final Type<RevealPayload> TYPE = new Type<>(McAiNetworking.id("reveal"));
    public static final StreamCodec<FriendlyByteBuf, RevealPayload> STREAM_CODEC = StreamCodec.of(
            (buffer, payload) -> {
                buffer.writeEnum(payload.phase());
                List<RevealCard> cards = payload.cards() == null ? List.of() : payload.cards();
                int size = Math.min(cards.size(), MAX_CARDS);
                buffer.writeVarInt(size);
                for (int i = 0; i < size; i++) {
                    cards.get(i).write(buffer);
                }
                buffer.writeUtf(payload.chosenId() == null ? "" : payload.chosenId(), MAX_CHOSEN);
                buffer.writeUtf(payload.reason() == null ? "" : payload.reason(), MAX_REASON);
            },
            buffer -> {
                RevealPhase phase = buffer.readEnum(RevealPhase.class);
                int size = Math.min(buffer.readVarInt(), MAX_CARDS);
                List<RevealCard> cards = new ArrayList<>(size);
                for (int i = 0; i < size; i++) {
                    cards.add(RevealCard.read(buffer));
                }
                return new RevealPayload(phase, List.copyOf(cards),
                        buffer.readUtf(MAX_CHOSEN), buffer.readUtf(MAX_REASON));
            }
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
