package cn.mcai.mixin;

import cn.mcai.session.FreezeController;
import net.minecraft.network.protocol.game.ServerboundContainerButtonClickPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundMoveVehiclePacket;
import net.minecraft.network.protocol.game.ServerboundPickItemPacket;
import net.minecraft.network.protocol.game.ServerboundPlaceRecipePacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundSetCreativeModeSlotPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The tick manager stops the world; these packet guards also prevent players
 * from moving or changing inventories while chat remains available.
 */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class ServerGamePacketListenerMixin {
    @Inject(method = "handleMovePlayer", at = @At("HEAD"), cancellable = true)
    private void mcai$blockMove(ServerboundMovePlayerPacket packet, CallbackInfo ci) {
        if (FreezeController.isFrozen()) {
            ci.cancel();
        }
    }

    @Inject(method = "handleMoveVehicle", at = @At("HEAD"), cancellable = true)
    private void mcai$blockVehicle(ServerboundMoveVehiclePacket packet, CallbackInfo ci) {
        if (FreezeController.isFrozen()) {
            ci.cancel();
        }
    }

    @Inject(method = "handlePlayerAction", at = @At("HEAD"), cancellable = true)
    private void mcai$blockAction(ServerboundPlayerActionPacket packet, CallbackInfo ci) {
        if (FreezeController.isFrozen()) {
            ci.cancel();
        }
    }

    @Inject(method = "handleUseItem", at = @At("HEAD"), cancellable = true)
    private void mcai$blockUseItem(ServerboundUseItemPacket packet, CallbackInfo ci) {
        if (FreezeController.isFrozen()) {
            ci.cancel();
        }
    }

    @Inject(method = "handleUseItemOn", at = @At("HEAD"), cancellable = true)
    private void mcai$blockUseItemOn(ServerboundUseItemOnPacket packet, CallbackInfo ci) {
        if (FreezeController.isFrozen()) {
            ci.cancel();
        }
    }

    @Inject(method = "handleInteract", at = @At("HEAD"), cancellable = true)
    private void mcai$blockInteract(ServerboundInteractPacket packet, CallbackInfo ci) {
        if (FreezeController.isFrozen()) {
            ci.cancel();
        }
    }

    @Inject(method = "handleContainerClick", at = @At("HEAD"), cancellable = true)
    private void mcai$blockContainerClick(ServerboundContainerClickPacket packet, CallbackInfo ci) {
        if (FreezeController.isFrozen()) {
            ci.cancel();
        }
    }

    @Inject(method = "handleContainerButtonClick", at = @At("HEAD"), cancellable = true)
    private void mcai$blockContainerButton(ServerboundContainerButtonClickPacket packet, CallbackInfo ci) {
        if (FreezeController.isFrozen()) {
            ci.cancel();
        }
    }

    @Inject(method = "handleSetCreativeModeSlot", at = @At("HEAD"), cancellable = true)
    private void mcai$blockCreativeSlot(ServerboundSetCreativeModeSlotPacket packet, CallbackInfo ci) {
        if (FreezeController.isFrozen()) {
            ci.cancel();
        }
    }

    @Inject(method = "handlePickItem", at = @At("HEAD"), cancellable = true)
    private void mcai$blockPickItem(ServerboundPickItemPacket packet, CallbackInfo ci) {
        if (FreezeController.isFrozen()) {
            ci.cancel();
        }
    }

    @Inject(method = "handlePlaceRecipe", at = @At("HEAD"), cancellable = true)
    private void mcai$blockRecipe(ServerboundPlaceRecipePacket packet, CallbackInfo ci) {
        if (FreezeController.isFrozen()) {
            ci.cancel();
        }
    }
}
