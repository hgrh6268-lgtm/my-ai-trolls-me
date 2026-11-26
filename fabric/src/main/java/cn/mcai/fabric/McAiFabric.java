package cn.mcai.fabric;

import cn.mcai.McAiMod;
import net.fabricmc.api.ModInitializer;

/** Fabric 服务端入口：只做“装平台实现 + 交给 common 初始化”这一件事。 */
public final class McAiFabric implements ModInitializer {

    @Override
    public void onInitialize() {
        McAiMod.init(new FabricPlatform(), new FabricServerHooks(), new FabricNetwork());
    }
}
