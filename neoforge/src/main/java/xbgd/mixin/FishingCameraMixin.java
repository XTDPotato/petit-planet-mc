package xbgd.mixin;

import net.minecraft.client.Camera;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import xbgd.ClientFishing;
import xbgd.ClientCatchInspection;
import xbgd.ClientKnockdown;
import xbgd.ClientShovel;
import net.minecraft.client.player.AbstractClientPlayer;

@Mixin(value = Camera.class, priority = 900)
abstract class FishingCameraMixin {
    @Shadow protected abstract void setPosition(Vec3 position);
    @Shadow protected abstract void setRotation(float yRot, float xRot);

    @Inject(method = "setup", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;getMaxZoom(F)F"))
    private void xbgd$liftPlantingCamera(BlockGetter level, Entity viewer, boolean detached, boolean mirrored,
                                        float partialTick, CallbackInfo ci) {
        var camera = (Camera) (Object) this;
        if (detached && !mirrored && ClientShovel.precisionCamera(camera)) {
            setRotation(camera.getYRot(), Math.min(85, camera.getXRot() + 15));
        }
    }

    @Inject(method = "setup", at = @At("RETURN"))
    private void xbgd$frameCast(BlockGetter level, Entity viewer, boolean detached, boolean mirrored,
                                float partialTick, CallbackInfo ci) {
        var camera = (Camera) (Object) this;
        if (detached && !mirrored && ClientShovel.precisionCamera(camera)) {
            setRotation(camera.getYRot(), Math.min(85, viewer.getViewXRot(partialTick) + 7));
            return;
        }
        if (!detached && viewer instanceof AbstractClientPlayer player && ClientKnockdown.active(player)) {
            setPosition(camera.getPosition().add(0, -ClientKnockdown.eyeDrop(player, partialTick), 0));
            return;
        }
        var shore = ClientCatchInspection.camera((Camera)(Object)this, viewer, partialTick);
        if (shore != null) {
            setPosition(shore.position());
            setRotation(shore.yaw(), shore.pitch());
            return;
        }
        Vec3 position = ClientFishing.cameraPosition((Camera)(Object)this, viewer, partialTick);
        if (position != null) setPosition(position);
        Vec3 rotation = ClientFishing.catchCameraRotation((Camera)(Object)this, viewer);
        if (rotation != null) setRotation((float)rotation.x, (float)rotation.y);
    }
}
