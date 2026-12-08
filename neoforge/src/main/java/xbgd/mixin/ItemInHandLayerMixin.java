package xbgd.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import xbgd.ClientTongs;
import xbgd.ClientParcels;
import xbgd.ClientShowcase;

@Mixin(ItemInHandLayer.class)
abstract class ItemInHandLayerMixin {
    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void xbgd$renderTongs(PoseStack pose, MultiBufferSource buffers, int light, LivingEntity entity,
                                 float limbSwing, float limbSpeed, float partial, float age, float yaw, float pitch,
                                 CallbackInfo callback) {
        if (!(entity instanceof AbstractClientPlayer player) || player.isInvisible()) return;
        if (ClientShowcase.visible(player)) {
            ClientShowcase.thirdPerson(player, pose, buffers, light, partial);
            callback.cancel();
        } else if (ClientParcels.active(player)) {
            callback.cancel();
        } else if (ClientTongs.showsTongs(player)) {
            ClientTongs.thirdPerson(player, pose, buffers, light);
            callback.cancel();
        }
    }
}
