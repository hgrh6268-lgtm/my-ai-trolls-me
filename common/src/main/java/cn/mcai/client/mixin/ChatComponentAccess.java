package cn.mcai.client.mixin;

import net.minecraft.client.GuiMessage;
import net.minecraft.client.gui.components.ChatComponent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

import java.util.List;

/**
 * 给 {@link cn.mcai.client.ClientChatSpeech} 用的后门：读写聊天记录本身。
 *
 * <p><b>为什么必须是 Mixin、不能是反射：</b>Fabric 正式环境里 Minecraft 的字段/方法名是
 * intermediary（{@code allMessages} 运行时叫 {@code field_2061}，
 * {@code refreshTrimmedMessages} 叫 {@code method_44813}），
 * 而反射里的字符串不会被 remap，{@code getDeclaredField("allMessages")} 在正式游戏里
 * 必然抛 {@code NoSuchFieldException}。开发环境用的是 named 名，所以"在 dev 里能用"
 * 完全不能说明问题（0.12.0 第一版就栽在这里）。
 * Mixin 注解里的字符串会在编译期 remap 成运行时名字，两边都对。</p>
 */
@Mixin(ChatComponent.class)
public interface ChatComponentAccess {

    /** 聊天记录原件（未折行、未裁剪的那份，插进去就会显示）。 */
    @Accessor("allMessages")
    List<GuiMessage> mcai$allMessages();

    /** 从原件重建显示行；插/删之后必须调一次才会真的上屏。 */
    @Invoker("refreshTrimmedMessages")
    void mcai$refreshTrimmedMessages();
}
