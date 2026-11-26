package cn.mcai.neoforge;

import net.minecraft.client.Minecraft;

/**
 * 只在客户端调用的一行转发。
 *
 * <p>单独放一个类，是为了让服务端加载 {@link NeoNetwork} 时不会顺带解析
 * {@code Minecraft} 这个客户端类（它的方法体只在客户端真正收包时执行）。</p>
 */
final class NeoClientAccess {

    private NeoClientAccess() {
    }

    static Minecraft client() {
        return Minecraft.getInstance();
    }
}
