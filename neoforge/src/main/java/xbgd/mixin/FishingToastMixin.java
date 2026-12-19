package xbgd.mixin;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.toasts.ToastComponent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import xbgd.ClientFishing;
import xbgd.ClientShovel;

@Mixin(ToastComponent.class)
abstract class FishingToastMixin {
    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void xbgd$hideDuringToolModes(GuiGraphics graphics, CallbackInfo ci) {
        if (ClientFishing.active() || ClientShovel.precisionHudOpen()) ci.cancel();
    }
}
