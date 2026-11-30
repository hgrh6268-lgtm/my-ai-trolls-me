package cn.mcai.client.mixin;

import cn.mcai.client.StealthRenderState;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * 披风的逐帧 alpha。
 *
 * <p>1.21.1 的 {@code ModelPart} 同时有 4 参和 5 参的 {@code render}，第 5 个参数
 * 是 ARGB 颜色。{@code PlayerModel.renderCloak} 只调了 4 参版（等于白色），
 * 这里重定向成 5 参版，把 alpha 字节按战甲阶段压下去。</p>
 */
@Mixin(PlayerModel.class)
public abstract class StealthCapeAlphaMixin {

    @Redirect(method = "renderCloak", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/client/model/geom/ModelPart;render("
                    + "Lcom/mojang/blaze3d/vertex/PoseStack;"
                    + "Lcom/mojang/blaze3d/vertex/VertexConsumer;II)V"))
    private void mcai$fadeCloak(ModelPart cloak, PoseStack poseStack, VertexConsumer buffer,
                                int packedLight, int packedOverlay) {
        float alpha = StealthRenderState.cloakAlpha();
        if (alpha >= 1.0F) {
            cloak.render(poseStack, buffer, packedLight, packedOverlay);
            return;
        }
        int a = Math.max(0, Math.min(255, (int) (alpha * 255.0F)));
        cloak.render(poseStack, buffer, packedLight, packedOverlay, (a << 24) | 0x00FFFFFF);
    }
}
