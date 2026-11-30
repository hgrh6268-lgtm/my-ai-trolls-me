package cn.mcai.client;

import net.minecraft.resources.ResourceLocation;

/**
 * 渲染线程内部传递的当帧隐身状态。
 *
 * <p>披风是独立的一层（{@code CapeLayer}），拿不到玩家实体，所以由披风层的
 * HEAD 注入把 alpha 和披风贴图放到 ThreadLocal，{@code PlayerModel.renderCloak}
 * 再取出来给顶点色乘 alpha。</p>
 */
public final class StealthRenderState {

    private static final ThreadLocal<Float> CLOAK_ALPHA = ThreadLocal.withInitial(() -> 1.0F);
    private static final ThreadLocal<ResourceLocation> CLOAK_TEXTURE = new ThreadLocal<>();

    private StealthRenderState() {
    }

    public static void setCloak(float alpha, ResourceLocation texture) {
        CLOAK_ALPHA.set(alpha);
        CLOAK_TEXTURE.set(texture);
    }

    public static float cloakAlpha() {
        return CLOAK_ALPHA.get();
    }

    public static ResourceLocation cloakTexture() {
        return CLOAK_TEXTURE.get();
    }
}
