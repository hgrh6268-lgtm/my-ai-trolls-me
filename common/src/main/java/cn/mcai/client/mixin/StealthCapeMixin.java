package cn.mcai.client.mixin;

import cn.mcai.client.StealthRenderState;
import cn.mcai.item.StealthState;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.layers.CapeLayer;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 隐身战甲：披风跟着一起隐。
 *
 * <p>原版披风只在 {@code isInvisible()} 或有隐身药效时跳过，而战甲渐显阶段
 * （第 5–8 分钟）已经没有隐身药效了，所以披风会整块实体挂在半透明的身上。
 * 这里：</p>
 * <ul>
 *   <li>完全透明的 5 分钟内直接不画披风；</li>
 *   <li>渐显阶段把 {@code entitySolid} 换成 {@code entityTranslucent}，并在
 *       {@link StealthCapeAlphaMixin} 里把顶点色 alpha 调低，做到和身体同步渐显。</li>
 * </ul>
 */
@Mixin(CapeLayer.class)
public abstract class StealthCapeMixin {

    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void mcai$hideCape(PoseStack poseStack, MultiBufferSource buffer, int packedLight,
                               AbstractClientPlayer player,
                               float limbSwing, float limbSwingAmount, float partialTick,
                               float ageInTicks, float netHeadYaw, float headPitch,
                               CallbackInfo ci) {
        float alpha = StealthState.armorAlpha(player, System.currentTimeMillis());
        StealthRenderState.setCloak(alpha, player.getSkin().capeTexture());
        if (alpha <= 0.01F) {
            ci.cancel();
        }
    }

    /**
     * 渐显阶段换半透明渲染类型，顶点 alpha 才会被混合。
     *
     * <p>不能按贴图从 {@code RenderType} 反查，直接取玩家皮肤里的披风贴图重建。</p>
     */
    @ModifyArg(method = "render", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/client/renderer/MultiBufferSource;getBuffer("
                    + "Lnet/minecraft/client/renderer/RenderType;)"
                    + "Lcom/mojang/blaze3d/vertex/VertexConsumer;"))
    private RenderType mcai$translucentCape(RenderType original) {
        float alpha = StealthRenderState.cloakAlpha();
        if (alpha <= 0.0F || alpha >= 1.0F) {
            return original;
        }
        ResourceLocation cape = StealthRenderState.cloakTexture();
        return cape == null ? original : RenderType.entityTranslucent(cape);
    }
}
