package cn.mcai.client.mixin;

import cn.mcai.client.ClientControlState;
import net.minecraft.client.player.Input;
import net.minecraft.client.player.KeyboardInput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(KeyboardInput.class)
public class KeyboardInputMixin {
    @Inject(method = "tick", at = @At("TAIL"))
    private void mcai$reverseMovement(boolean slowDown, float slowDownFactor, CallbackInfo ci) {
        if (!ClientControlState.isReversed()) {
            return;
        }

        Input input = (Input) (Object) this;
        input.forwardImpulse = -input.forwardImpulse;
        input.leftImpulse = -input.leftImpulse;

        boolean forward = input.up;
        input.up = input.down;
        input.down = forward;

        boolean left = input.left;
        input.left = input.right;
        input.right = left;
    }
}
