package xbgd.mixin;

import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import xbgd.ClientParcels;

@Mixin(value = KeyboardHandler.class, priority = 1100)
abstract class PickupKeyMixin {
    @Inject(method = "keyPress", at = @At("HEAD"), cancellable = true)
    private void xbgd$pickup(long window, int key, int scan, int action, int modifiers, CallbackInfo callback) {
        if (window == Minecraft.getInstance().getWindow().getWindow() &&
                (xbgd.ClientExhaustion.interceptKey(key,scan,action)
                        || xbgd.ClientFishing.interceptKey(key,scan,action) || ClientParcels.pickupKey(key, action)))
            callback.cancel();
    }
}
