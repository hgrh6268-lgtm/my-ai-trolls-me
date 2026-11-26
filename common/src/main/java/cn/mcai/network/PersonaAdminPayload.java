package cn.mcai.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * 人物预设的管理请求（客户端 → 服务端）。
 *
 * @param op     {@code list} / {@code save} / {@code delete}
 * @param name   预设名
 * @param prompt 预设正文（{@code save} 时使用）
 */
public record PersonaAdminPayload(String op, String name, String prompt)
        implements CustomPacketPayload {
    public static final int MAX_OP = 12;
    public static final int MAX_NAME = 48;
    public static final int MAX_PROMPT = 6_000;

    public static final Type<PersonaAdminPayload> TYPE =
            new Type<>(McAiNetworking.id("persona_admin"));
    public static final StreamCodec<FriendlyByteBuf, PersonaAdminPayload> STREAM_CODEC =
            StreamCodec.of(
                    (buffer, payload) -> {
                        buffer.writeUtf(payload.op() == null ? "" : payload.op(), MAX_OP);
                        buffer.writeUtf(payload.name() == null ? "" : payload.name(), MAX_NAME);
                        buffer.writeUtf(payload.prompt() == null ? "" : payload.prompt(), MAX_PROMPT);
                    },
                    buffer -> new PersonaAdminPayload(buffer.readUtf(MAX_OP),
                            buffer.readUtf(MAX_NAME), buffer.readUtf(MAX_PROMPT))
            );

    public PersonaAdminPayload {
        op = op == null ? "" : op;
        name = name == null ? "" : name;
        prompt = prompt == null ? "" : prompt;
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
