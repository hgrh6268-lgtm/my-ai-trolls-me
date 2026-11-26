package cn.mcai.neoforge.client;

import cn.mcai.client.ClientBootstrap;
import cn.mcai.neoforge.NeoNetwork;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;

/** NeoForge 客户端入口。 */
@Mod(value = "mcai", dist = Dist.CLIENT)
public final class McAiNeoForgeClient {

    public McAiNeoForgeClient(IEventBus modBus) {
        ClientBootstrap.init(new NeoClientHooks(modBus), NeoNetwork.get());
    }
}
