package cn.mcai.client.mixin;

import cn.mcai.item.StealthState;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 隐身战甲的护甲层渲染：全隐阶段整层不画，渐变阶段让 alpha 生效。
 *
 * <p>原版隐身药效只藏身体不藏护甲，所以必须这里拦一层；隐身战甲自己的
 * 半透明材质负责 8 分钟后的"只剩战甲半透明"外观。</p>
 */
@Mixin(HumanoidArmorLayer.class)
public abstract class StealthArmorLayerMixin<T extends LivingEntity> {

    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void mcai$hideArmorWhileStealth(PoseStack poseStack, MultiBufferSource buffer,
                                            int packedLight, T entity,
                                            float limbSwing, float limbSwingAmount,
                                            float partialTick, float ageInTicks,
                                            float netHeadYaw, float headPitch,
                                            CallbackInfo ci) {
        if (!(entity instanceof Player player)) {
            return;
        }
        float alpha = StealthState.armorAlpha(player, System.currentTimeMillis());
        if (alpha <= 0.01F) {
            ci.cancel();
        }
    }
}
