package cn.mcai.mixin;

import cn.mcai.item.StealthState;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 隐身窗口内（5 分钟全隐 + 渐显头 1 分钟）：脚步声静音（不靠潜行，避免降速）。 */
@Mixin(Entity.class)
public abstract class StealthSoundMixin {

    @Inject(method = "playStepSound", at = @At("HEAD"), cancellable = true)
    private void mcai$muteSteps(BlockPos pos, BlockState state, CallbackInfo ci) {
        if ((Object) this instanceof Player player
                && StealthState.isArmorUnseen(player, System.currentTimeMillis())) {
            ci.cancel();
        }
    }
}
