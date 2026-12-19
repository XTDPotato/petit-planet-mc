package xbgd;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ModelEvent;
import org.joml.Quaternionf;
import org.joml.Vector3f;

final class FishingCatchVisual {
    static final int LIFT = 1500, GRIP_TETHER_END = 2490;
    private static final ModelResourceLocation CLAMP = ModelResourceLocation.standalone(Xbgd.id("item/fishing_grip"));
    private static final Vec3 JAWS = new Vec3(0, -.341, 0);
    record Contact(Vec3 palm, Vec3 cradle) {}

    static void register(IEventBus bus) {
        bus.addListener((ModelEvent.RegisterAdditional event) -> event.register(CLAMP));
    }

    static float settle(float elapsed, boolean embrace) {
        return MealArt.smooth((elapsed - (embrace ? 2230 : 1900)) / (embrace ? 1320 : 950));
    }

    static void pose(PlayerModel<?> model, float elapsed, boolean embrace) {
        float reach = MealArt.smooth((elapsed - (embrace ? 1920 : 1710)) / 690);
        float hold = settle(elapsed, embrace);
        if (embrace) {
            float up = Mth.lerp(hold, -1.16f, -2.22f);
            arm(model.rightArm, reach, up, -.11f, .35f);
            arm(model.leftArm, reach, up, .11f, -.35f);
        } else {
            arm(model.rightArm, hold, -1.14f, .33f, .22f);
            arm(model.leftArm, reach, Mth.lerp(hold, -1.47f, -1.72f), -.49f, .21f);
        }
        model.body.xRot *= 1 - hold;
        model.rightLeg.xRot *= 1 - hold;
        model.leftLeg.xRot *= 1 - hold;
        model.head.xRot *= 1 - reach;
        model.head.yRot = 0;
    }

    private static void arm(ModelPart arm, float blend, float pitch, float yaw, float roll) {
        arm.xRot = Mth.lerp(blend, arm.xRot, pitch);
        arm.yRot = Mth.lerp(blend, arm.yRot, yaw);
        arm.zRot = Mth.lerp(blend, arm.zRot, roll);
    }

    static Contact contacts(AbstractClientPlayer player, PlayerModel<?> model, PoseStack pose) {
        var camera = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        boolean slim = player.getSkin().model() == net.minecraft.client.resources.PlayerSkin.Model.SLIM;
        Vec3 left = hand(pose, model.leftArm, false, slim).add(camera);
        Vec3 right = hand(pose, model.rightArm, true, slim).add(camera);
        return new Contact(left, left.lerp(right, .5));
    }

    private static Vec3 hand(PoseStack pose, ModelPart arm, boolean right, boolean slim) {
        pose.pushPose();
        FishingRodRender.grip(pose, arm, right, slim);
        Vec3 result = new Vec3(pose.last().pose().transformPosition(0, 0, 0, new Vector3f()));
        pose.popPose();
        return result;
    }

    static Vec3 jaw(Contact contact, float facing, float elapsed) {
        return clampPalm(contact, facing).add(rotate(clampRotation(facing, elapsed), JAWS));
    }

    private static Vec3 clampPalm(Contact contact, float facing) {
        return contact.palm().add(Vec3.directionFromRotation(0, facing).scale(.06));
    }

    private static Quaternionf clampRotation(float facing, float elapsed) {
        return Axis.YP.rotationDegrees(-facing).mul(Axis.XP.rotationDegrees(-23 * (1 - settle(elapsed, false))));
    }

    static void clamp(PoseStack pose, MultiBufferSource buffers, int light, Contact contact, float facing,
                      float elapsed, float scale) {
        var mc = Minecraft.getInstance();
        pose.pushPose();
        Vec3 palm = clampPalm(contact, facing);
        pose.translate(palm.x, palm.y, palm.z);
        pose.mulPose(clampRotation(facing, elapsed));
        pose.scale(scale, scale, scale);
        mc.getItemRenderer().render(new ItemStack(Xbgd.ROD.get()), ItemDisplayContext.NONE, false, pose,
                buffers, light, OverlayTexture.NO_OVERLAY, mc.getModelManager().getModel(CLAMP));
        pose.popPose();
    }

    static void fish(PoseStack pose, MultiBufferSource buffers, int light, ItemStack fish, Vec3 mouth, float facing,
                     float elapsed, boolean embrace, float grip, Contact contact) {
        var species = AquaticCatalog.of(fish);
        if (species == null) return;
        var model = AquaticDisplay.of(species);
        float pitch = -(77 + 13 * grip + (float)Math.sin(elapsed / 102) * (10 - 6 * grip));
        float turn = (float)Math.sin(elapsed / 135) * (18 - 12 * grip) + 20 * grip;
        float scale = (float)(.7 / model.length());
        Vec3 pivot = model.mouthContact();
        var rotation = Axis.YP.rotationDegrees(-facing + turn).mul(Axis.ZP.rotationDegrees(pitch));
        if (embrace) {
            float size = MealArt.smooth((elapsed - 330) / 920);
            scale = (float)Mth.lerp(size, scale, 2.58 / model.length());
            var level = Axis.YP.rotationDegrees(-facing + 12)
                    .mul(Axis.ZP.rotationDegrees(-(5 + (float)Math.sin(elapsed / 210) * 2)));
            rotation.slerp(level, grip);
            if (contact != null) {
                double belly = Math.min(.32, model.belly() * scale);
                Vec3 base = contact.cradle().add(Vec3.directionFromRotation(0, facing).scale(.16))
                        .add(0, .05 + belly, 0);
                mouth = mouth.lerp(base.add(rotate(rotation, pivot.scale(scale))), grip);
            }
        }
        pose.pushPose();
        pose.translate(mouth.x, mouth.y, mouth.z);
        pose.mulPose(rotation);
        pose.scale(scale, scale, scale);
        pose.translate(-pivot.x, -pivot.y, -pivot.z);
        var mc = Minecraft.getInstance();
        mc.getItemRenderer().renderStatic(fish, ItemDisplayContext.NONE, light, OverlayTexture.NO_OVERLAY,
                pose, buffers, mc.level, 0);
        pose.popPose();
    }

    private static Vec3 rotate(Quaternionf rotation, Vec3 point) {
        return new Vec3(rotation.transform(point.toVector3f()));
    }

}
