package cn.mcai.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * 指令库的管理请求（客户端 → 服务端）。
 *
 * <p>一个包覆盖所有操作，避免为每个按钮加一个 payload：</p>
 * <ul>
 *   <li>{@code list}：拉取完整清单；</li>
 *   <li>{@code save}：新增/修改自定义指令，{@code json} 是动作定义；</li>
 *   <li>{@code delete}：删除自定义指令；</li>
 *   <li>{@code toggle}：启停任意指令；</li>
 *   <li>{@code reload}：重新读内置资源与自定义文件。</li>
 * </ul>
 */
public record ActionAdminPayload(String op, String id, String json, boolean enabled)
        implements CustomPacketPayload {
    public static final int MAX_OP = 12;
    public static final int MAX_ID = 64;
    public static final int MAX_JSON = 8_000;

    public static final Type<ActionAdminPayload> TYPE =
            new Type<>(McAiNetworking.id("action_admin"));
    public static final StreamCodec<FriendlyByteBuf, ActionAdminPayload> STREAM_CODEC =
            StreamCodec.of(
                    (buffer, payload) -> {
                        buffer.writeUtf(payload.op() == null ? "" : payload.op(), MAX_OP);
                        buffer.writeUtf(payload.id() == null ? "" : payload.id(), MAX_ID);
                        buffer.writeUtf(payload.json() == null ? "" : payload.json(), MAX_JSON);
                        buffer.writeBoolean(payload.enabled());
                    },
                    buffer -> new ActionAdminPayload(buffer.readUtf(MAX_OP), buffer.readUtf(MAX_ID),
                            buffer.readUtf(MAX_JSON), buffer.readBoolean())
            );

    public ActionAdminPayload {
        op = op == null ? "" : op;
        id = id == null ? "" : id;
        json = json == null ? "" : json;
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
