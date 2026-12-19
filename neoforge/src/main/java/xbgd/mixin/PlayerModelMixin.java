package xbgd.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.entity.LivingEntity;
import org.joml.Quaternionf;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import xbgd.CapeBodyPose;
import xbgd.ClientTongs;
import xbgd.ClientExhaustion;
import xbgd.ClientKnockdown;
import xbgd.ClientParcels;
import xbgd.ClientPick;
import xbgd.ClientShowcase;
import xbgd.ClientShovel;
import xbgd.ClientNet;

@Mixin(PlayerModel.class)
abstract class PlayerModelMixin implements CapeBodyPose {
    @Unique private boolean xbgd$posed;
    @Unique private float xbgd$bodyZ;
    @Unique private float xbgd$headZ;
    @Unique private PartPose xbgd$vanillaBody;
    @Unique private Runnable xbgd$restorePose;

    @Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", at = @At("HEAD"))
    private void xbgd$resetTongs(LivingEntity entity, float walk, float speed, float age, float yaw, float pitch,
                                CallbackInfo callback) {
        if (xbgd$restorePose != null) {
            xbgd$restorePose.run();
            xbgd$restorePose = null;
        }
        if (!xbgd$posed) return;
        var model = (PlayerModel<?>)(Object)this;
        model.body.z = xbgd$bodyZ;
        model.head.z = xbgd$headZ;
        xbgd$posed = false;
    }

    @Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", at = @At("TAIL"))
    private void xbgd$poseTongs(LivingEntity entity, float walk, float speed, float age, float yaw, float pitch,
                               CallbackInfo callback) {
        var model = (PlayerModel<?>)(Object)this;
        xbgd$vanillaBody = model.body.storePose();
        if (entity instanceof AbstractClientPlayer player) xbgd$applyAnimation(player, model);
    }

    @Unique
    private void xbgd$applyAnimation(AbstractClientPlayer player, PlayerModel<?> model) {
        boolean down = ClientKnockdown.active(player);
        if (down || ClientPick.active(player) || ClientShovel.reacting(player)) xbgd$restorePose = ClientKnockdown.savePose(model);
        if (down) {
            xbgd$poseHeldTool(player, model);
            ClientKnockdown.pose(player, model);
            return;
        }
        xbgd$poseHeldTool(player, model);
        if (ClientExhaustion.active(player, 0)
                && !ClientTongs.inspecting(player) && !ClientNet.inspecting(player)) {
            ClientExhaustion.posePlayer(player, model);
        }
    }

    @Unique
    private void xbgd$poseHeldTool(AbstractClientPlayer player, PlayerModel<?> model) {
        if (ClientParcels.active(player)) {
            ClientParcels.posePlayer(player, model);
        } else if (ClientShowcase.visible(player)) {
            ClientShowcase.posePlayer(player, model);
        } else if (ClientShowcase.directPick(player)) {
            ClientPick.pose(player, model, 1);
            model.leftSleeve.copyFrom(model.leftArm);
            model.rightSleeve.copyFrom(model.rightArm);
        } else if (ClientShovel.posePrecision(player, model)) {
            return;
        } else if (ClientNet.holding(player)) {
            ClientNet.pose(player, model, 1);
        } else if (ClientTongs.showsTongs(player)) {
            xbgd$bodyZ = model.body.z;
            xbgd$headZ = model.head.z;
            xbgd$posed = true;
            ClientTongs.posePlayer(player, model);
        }
    }

    @Override
    public void xbgd$followBody(PoseStack pose) {
        var original = xbgd$vanillaBody;
        var body = ((PlayerModel<?>)(Object)this).body;
        if (original == null || (original.x == body.x && original.y == body.y && original.z == body.z
                && original.xRot == body.xRot && original.yRot == body.yRot && original.zRot == body.zRot)) return;
        // Apply only the mod's body transform; vanilla still handles cape sway and crouch.
        pose.translate(body.x / 16, body.y / 16, body.z / 16);
        pose.mulPose(new Quaternionf().rotationZYX(body.zRot, body.yRot, body.xRot));
        pose.mulPose(new Quaternionf().rotationZYX(original.zRot, original.yRot, original.xRot).conjugate());
        pose.translate(-original.x / 16, -original.y / 16, -original.z / 16);
    }
}
