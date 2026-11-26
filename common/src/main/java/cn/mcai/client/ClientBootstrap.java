package cn.mcai.client;

import cn.mcai.network.ActionAdminPayload;
import cn.mcai.network.ActionListPayload;
import cn.mcai.network.AiStatusPayload;
import cn.mcai.network.ConfigRequestPayload;
import cn.mcai.network.ConfigSyncPayload;
import cn.mcai.network.ConfigUpdatePayload;
import cn.mcai.network.ControlEffectPayload;
import cn.mcai.network.PersonaAdminPayload;
import cn.mcai.network.PersonaListPayload;
import cn.mcai.network.ResetDefaultsPayload;
import cn.mcai.network.RevealPayload;
import cn.mcai.network.TestRequestPayload;
import cn.mcai.network.TestResultPayload;
import cn.mcai.network.TriggerEventPayload;
import cn.mcai.network.TtsAudioPayload;
import cn.mcai.network.TtsTestPayload;
import cn.mcai.network.VoiceScanPayload;
import cn.mcai.platform.ClientHooks;
import cn.mcai.platform.ClientNet;
import cn.mcai.platform.NetworkRegistrar;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import org.lwjgl.glfw.GLFW;

/**
 * 客户端入口的公共部分：按键、HUD、断线清理、收包分发。
 *
 * <p>加载器模块只负责调 {@link #init}，并把 {@link ClientHooks} 与
 * {@link NetworkRegistrar} 的实现传进来。</p>
 */
public final class ClientBootstrap {
    private static final KeyMapping OPEN_CONFIG = new KeyMapping(
            "打开 AI 配置",
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_O,
            "MC AI"
    );

    private ClientBootstrap() {
    }

    public static void init(ClientHooks hooks, NetworkRegistrar network) {
        ClientNet.install(hooks);
        hooks.registerKeyMapping(OPEN_CONFIG);
        registerNetwork(network);

        hooks.onHudRender(ClientAiStatus::renderHud);

        hooks.onClientTick(client -> {
            while (OPEN_CONFIG.consumeClick()) {
                if (client.player != null && ClientNet.canSend(ConfigRequestPayload.TYPE)) {
                    ClientNet.send(ConfigRequestPayload.INSTANCE);
                }
            }
        });

        hooks.onDisconnect(() -> {
            ClientControlState.clear();
            ClientAiStatus.clear();
            ClientTestState.clear();
            ClientTtsPlayer.stop();
        });
    }

    /**
     * 客户端注册：S2C 带处理器；C2S 只登记类型（自己发得出去就行）。
     *
     * <p>NeoForge 的注册器不允许同一方向注册两次，所以这里必须一次列全。</p>
     */
    private static void registerNetwork(NetworkRegistrar network) {
        network.onS2C(ConfigSyncPayload.TYPE,
                (payload, client) -> {
                    if (client.screen instanceof AiConfigScreen open) {
                        // 面板已经开着：原地刷值，别整屏重开（重开会把页签弹回“模型”）
                        open.applySync(payload);
                    } else {
                        client.setScreen(new AiConfigScreen(payload));
                    }
                });

        network.onS2C(ControlEffectPayload.TYPE,
                (payload, client) -> ClientControlState.apply(payload));

        network.onS2C(AiStatusPayload.TYPE,
                (payload, client) -> ClientAiStatus.apply(payload));

        network.onS2C(TestResultPayload.TYPE,
                (payload, client) -> ClientTestState.apply(payload));

        network.onS2C(TtsAudioPayload.TYPE,
                (payload, client) -> ClientTtsPlayer.play(payload));

        network.onS2C(PersonaListPayload.TYPE,
                (payload, client) -> AiConfigScreen.acceptPersonas(payload));

        network.onS2C(ActionListPayload.TYPE,
                (payload, client) -> ActionLibraryScreen.accept(payload));

        network.onS2C(RevealPayload.TYPE,
                (payload, client) -> {
                    if (client.player == null) {
                        return;
                    }
                    // 玩家正在打字时不抢屏幕，避免求情打到一半被打断
                    if (client.screen instanceof ChatScreen) {
                        return;
                    }
                    client.setScreen(new RevealScreen(payload));
                });

    }

    /** 断线时清干净，避免上一局的 HUD 与语音残留。 */
    public static void onDisconnected(Minecraft client) {
        ClientControlState.clear();
        ClientAiStatus.clear();
        ClientTestState.clear();
        ClientTtsPlayer.stop();
    }
}
