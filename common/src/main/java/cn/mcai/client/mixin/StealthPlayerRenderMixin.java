package cn.mcai.client.mixin;

import cn.mcai.item.StealthState;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArgs;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.injection.invoke.arg.Args;

/**
 * 隐身战甲的逐帧 alpha 渲染。
 *
 * <p>1.21.1 的 {@code EntityModel.renderToBuffer(..., int color)} 最后一个参数是 ARGB；
 * 用 {@code @ModifyArgs} 改它的 alpha 字节，同时把 {@code getRenderType} 的返回值
 * 换成 translucent，就能做连续渐变。影子半径同样按比例缩。</p>
 *
 * <p><b>坑</b>：不能用 {@code @ModifyVariable} 去改 {@code getRenderType} 的返回值——
 * 真实客户端里那个方法没有匹配的局部变量，mixin 应用会抛
 * {@code InvalidImplicitDiscriminatorException: Found 0 candidate variables}，
 * 直接让渲染线程崩溃、游戏黑屏。改返回值必须用 cancellable 的 RETURN 注入。</p>
 */
@Mixin(LivingEntityRenderer.class)
public abstract class StealthPlayerRenderMixin<T extends LivingEntity> {

    /** render 入口记下当前 alpha 和贴图，供 getRenderType / renderToBuffer 使用。 */
    @Inject(method = "render", at = @At("HEAD"))
    private void mcai$rememberAlpha(T entity, float limbSwing, float limbSwingAmount,
                                    PoseStack poseStack, MultiBufferSource buffer, int packedLight,
                                    CallbackInfo ci) {
        float alpha = entity instanceof Player player
                ? StealthState.armorAlpha(player, System.currentTimeMillis()) : 1.0F;
        CURRENT_ALPHA.set(alpha);
        CURRENT_TEXTURE.set(entity instanceof Player player
                ? Minecraft.getInstance().getEntityRenderDispatcher()
                        .getRenderer(player).getTextureLocation(player)
                : null);
    }

    /**
     * 渐变中把 getRenderType 的返回值换成 translucent，顶点 alpha 才会生效。
     */
    @Inject(method = "getRenderType", at = @At("RETURN"), cancellable = true)
    private void mcai$translucentWhileFading(T entity, boolean bodyVisible,
                                             boolean translucentForNormal, boolean emissive,
                                             CallbackInfoReturnable<RenderType> cir) {
        float alpha = CURRENT_ALPHA.get();
        if (alpha > 0.0F && alpha < 1.0F && entity instanceof Player) {
            ResourceLocation texture = CURRENT_TEXTURE.get();
            if (texture != null) {
                cir.setReturnValue(RenderType.entityTranslucent(texture));
            }
        }
    }

    /** 直接改 renderToBuffer 的第 5 个参数（color）的 alpha 字节。 */
    @ModifyArgs(method = "render", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/client/model/EntityModel;renderToBuffer("
                    + "Lcom/mojang/blaze3d/vertex/PoseStack;"
                    + "Lcom/mojang/blaze3d/vertex/VertexConsumer;III)V"))
    private void mcai$applyAlpha(Args args, T entity, float limbSwing, float limbSwingAmount,
                                 PoseStack poseStack, MultiBufferSource buffer, int packedLight) {
        if (!(entity instanceof Player player)) {
            return;
        }
        float alpha = StealthState.armorAlpha(player, System.currentTimeMillis());
        if (alpha >= 1.0F) {
            return;
        }
        int color = args.get(4);
        int a = Math.max(0, Math.min(255, (int) (alpha * 255.0F)));
        args.set(4, (color & 0x00FFFFFF) | (a << 24));
    }

    /** 影子随 alpha 缩小，全隐时为 0。 */
    @Inject(method = "getShadowRadius", at = @At("RETURN"), cancellable = true)
    private void mcai$shadowFollowsAlpha(T entity, CallbackInfoReturnable<Float> cir) {
        if (!(entity instanceof Player player)) {
            return;
        }
        float alpha = StealthState.armorAlpha(player, System.currentTimeMillis());
        if (alpha < 1.0F) {
            cir.setReturnValue(cir.getReturnValue() * alpha);
        }
    }

    private static final ThreadLocal<Float> CURRENT_ALPHA = ThreadLocal.withInitial(() -> 1.0F);
    private static final ThreadLocal<ResourceLocation> CURRENT_TEXTURE = new ThreadLocal<>();
}
