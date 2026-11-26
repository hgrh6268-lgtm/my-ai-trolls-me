package cn.mcai.network;

import net.minecraft.resources.ResourceLocation;

/**
 * 通道标识工具。
 *
 * <p>包的<b>注册</b>分两边写：服务端在 {@code McAiMod.registerNetwork}，
 * 客户端在 {@code ClientBootstrap}。原因是 NeoForge 的 {@code PayloadRegistrar}
 * 把“类型 + 处理器”绑在一次调用里，同一方向不能注册两遍；
 * 所以每一侧都要把自己收不到的方向也注册成“只有类型、没有处理器”。</p>
 */
public final class McAiNetworking {
    public static final String MOD_ID = "mcai";

    private McAiNetworking() {
    }

    public static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(MOD_ID, path);
    }
}
