package xbgd.mixin;

import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import xbgd.ClientCatchInspection;

@Mixin(MouseHandler.class)
abstract class ShoreMouseMixin {
    @Shadow private double accumulatedDX;
    @Shadow private double accumulatedDY;

    @Inject(method = "turnPlayer", at = @At("HEAD"), cancellable = true)
    private void xbgd$holdShoreInspectionView(double frameTime, CallbackInfo callback) {
        if (ClientCatchInspection.active()) {
            accumulatedDX = accumulatedDY = 0;
            callback.cancel();
        }
    }
}
