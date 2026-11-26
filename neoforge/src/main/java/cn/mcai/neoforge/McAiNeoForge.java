package cn.mcai.neoforge;

import cn.mcai.McAiMod;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;

/** NeoForge 入口：装平台实现、挂延迟注册器与网络事件，其余交给 common。 */
@Mod("mcai")
public final class McAiNeoForge {

    public McAiNeoForge(IEventBus modBus) {
        NeoPlatform platform = new NeoPlatform();
        platform.attach(modBus);

        NeoNetwork network = NeoNetwork.get();
        modBus.addListener(network::onRegisterPayloads);

        McAiMod.init(platform, new NeoServerHooks(), network);
    }
}
