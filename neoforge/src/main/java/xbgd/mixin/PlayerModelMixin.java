package xbgd.mixin;

import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import xbgd.ClientTongs;
import xbgd.ClientExhaustion;
import xbgd.ClientParcels;
import xbgd.ClientShowcase;

@Mixin(PlayerModel.class)
abstract class PlayerModelMixin {
    @Unique private boolean xbgd$posed;
    @Unique private float xbgd$bodyZ;
    @Unique private float xbgd$headZ;

    @Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", at = @At("HEAD"))
    private void xbgd$resetTongs(LivingEntity entity, float walk, float speed, float age, float yaw, float pitch,
                                CallbackInfo callback) {
        if (!xbgd$posed) return;
        var model = (PlayerModel<?>)(Object)this;
        model.body.z = xbgd$bodyZ;
        model.head.z = xbgd$headZ;
        xbgd$posed = false;
    }

    @Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", at = @At("TAIL"))
    private void xbgd$poseTongs(LivingEntity entity, float walk, float speed, float age, float yaw, float pitch,
                               CallbackInfo callback) {
        if (entity instanceof AbstractClientPlayer player && ClientExhaustion.active(player, 0)) {
            ClientExhaustion.posePlayer(player, (PlayerModel<?>)(Object)this);
        } else if (entity instanceof AbstractClientPlayer player && ClientParcels.active(player)) {
            ClientParcels.posePlayer(player, (PlayerModel<?>)(Object)this);
        } else if (entity instanceof AbstractClientPlayer player && ClientShowcase.visible(player)) {
            ClientShowcase.posePlayer(player, (PlayerModel<?>)(Object)this);
        } else if (entity instanceof AbstractClientPlayer player && ClientTongs.showsTongs(player)) {
            var model = (PlayerModel<?>)(Object)this;
            xbgd$bodyZ = model.body.z;
            xbgd$headZ = model.head.z;
            xbgd$posed = true;
            ClientTongs.posePlayer(player, model);
        }
    }
}
