package cn.mcai.mixin;

import cn.mcai.item.StealthState;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.targeting.TargetingConditions;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 生物目标判定：隐身窗口内（5 分钟全隐 + 渐显头 1 分钟）的玩家对僵尸等生物完全不可见。
 *
 * <p>原版隐身药效在近距离（约 2 格）仍会被识破，这里在目标条件上再挡一次，
 * 保证贴脸也不追；第 6 分钟起恢复正常索敌，此时肉眼也已经能看到轮廓。</p>
 */
@Mixin(TargetingConditions.class)
public abstract class StealthTargetingMixin {

    @Inject(method = "test", at = @At("HEAD"), cancellable = true)
    private void mcai$ignoreStealthPlayer(LivingEntity observer, LivingEntity target,
                                          CallbackInfoReturnable<Boolean> cir) {
        if (target instanceof Player player
                && StealthState.isArmorUnseen(player, System.currentTimeMillis())) {
            cir.setReturnValue(false);
        }
    }
}
