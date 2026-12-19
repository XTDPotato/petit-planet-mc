package xbgd.mixin;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import xbgd.ClientExhaustion;
import xbgd.ClientCatchInspection;

@Mixin(KeyMapping.class)
abstract class KeyMappingMixin {
    @Inject(method = "click", at = @At("HEAD"), cancellable = true)
    private static void xbgd$blockExhaustedActions(InputConstants.Key key, CallbackInfo callback) {
        if (ClientCatchInspection.blocksKey(key) || ClientExhaustion.blocksKey(key)) callback.cancel();
    }
}
