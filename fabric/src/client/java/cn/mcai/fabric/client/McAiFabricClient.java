package cn.mcai.fabric.client;

import cn.mcai.client.ClientBootstrap;
import net.fabricmc.api.ClientModInitializer;

/** Fabric 客户端入口。 */
public final class McAiFabricClient implements ClientModInitializer {

    @Override
    public void onInitializeClient() {
        ClientBootstrap.init(new FabricClientHooks(), new FabricClientNetwork());
    }
}
