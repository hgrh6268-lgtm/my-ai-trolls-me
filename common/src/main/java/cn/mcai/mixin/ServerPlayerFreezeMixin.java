package cn.mcai.mixin;

import cn.mcai.session.FreezeController;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerPlayer.class)
public abstract class ServerPlayerFreezeMixin {
    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void mcai$blockPlayerTick(CallbackInfo ci) {
        if (FreezeController.isFrozen()) {
            ci.cancel();
        }
    }
}
