package xbgd;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import org.joml.Quaternionf;
import org.joml.Vector3f;

final class GroundToolRender {
    private static final ModelResourceLocation SHOVEL = ModelResourceLocation.standalone(Xbgd.id("item/planet_shovel_held"));
    static final ModelResourceLocation PICK = ModelResourceLocation.standalone(Xbgd.id("item/planet_pick_held"));
    private static final ModelResourceLocation BUCKET = wateringModel("bucket");
    private static final ModelResourceLocation FILLED = wateringModel("bucket_full");
    private static final ModelResourceLocation LADLE = wateringModel("ladle");
    private static boolean viewHand;

    static boolean renderingViewHand() { return viewHand; }

    private static ModelResourceLocation wateringModel(String part) {
        return ModelResourceLocation.standalone(Xbgd.id("item/watering/" + part));
    }

    static void register(IEventBus bus) {
        bus.addListener((ModelEvent.RegisterAdditional event) -> {
            event.register(SHOVEL);
            event.register(PICK);
            event.register(BUCKET);
            event.register(FILLED);
            event.register(LADLE);
        });
    }

    static void thirdPerson(AbstractClientPlayer player, PlayerModel<?> model, ItemStack item, float amount,
                            PoseStack pose, MultiBufferSource buffers, int light) {
        if (amount <= 0) return;
        if (item.is(Xbgd.PICK.get())) {
            var main = player.getMainArm() == HumanoidArm.RIGHT ? model.rightArm : model.leftArm;
            var handPose = new PoseStack();
            main.translateAndRotate(handPose);
            var offset = ClientPick.palmOffset(player);
            var grip = handPose.last().pose().transformPosition(-offset / 16,
                    PickAnimation.palmY(offset) / 16, 0, new Vector3f());
            var swing = ClientPick.sample(player, Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false));
            float impact = swing.impactPhase();
            if (swing.kind() != PickMining.Kind.AIR && swing.phase() > impact - .10f
                    && swing.phase() < impact + .08f && amount > .95f) {
                pickTrail(swing, pose, buffers);
            }
            pose.pushPose();
            pose.translate(grip.x, grip.y, grip.z);
            pose.mulPose(swing.tool());
            float scale = PickAnimation.SCALE * amount;
            pose.scale(scale, scale, scale);
            pose.translate(0, (8 - PickAnimation.MAIN_GRIP) / 16, 0);
            render(item, pose, buffers, light);
            pose.popPose();
            return;
        }
        boolean precision = ClientPrecisionPlanting.posing(player);
        if (ClientShovel.watering(player)) {
            var arm = player.getMainArm();
            renderWatering(player, handGrip(model, arm), handGrip(model, arm.getOpposite()),
                    ClientShovel.waterPose(player), pose, buffers, light, amount, false);
            return;
        }
        if (renderPlantingMaterial(player, model, pose, buffers, light)) return;
        var hand = precision ? HumanoidArm.RIGHT : player.getMainArm();
        var primary = new PoseStack();
        var secondary = new PoseStack();
        model.translateToHand(hand, primary);
        model.translateToHand(hand.getOpposite(), secondary);
        var grip = palm(primary, hand);
        var shaft = palm(secondary, hand.getOpposite()).sub(grip);
        float separation = shaft.length();
        if (separation < .001f) return;

        float primaryY = 13f, secondaryY = 5.75f;
        pose.pushPose();
        pose.translate(grip.x, grip.y, grip.z);
        pose.mulPose(new Quaternionf().rotationTo(0, -1, 0, shaft.x / separation, shaft.y / separation,
                shaft.z / separation));
        pose.scale(amount, separation * 16 / (primaryY - secondaryY) * amount, amount);
        pose.translate(0, (8 - primaryY) / 16, 0);
        render(item, pose, buffers, light);
        pose.popPose();
    }

    private static void pickTrail(PickAnimation swing, PoseStack pose, MultiBufferSource buffers) {
        var ink = buffers.getBuffer(RenderType.debugQuads());
        float impact = swing.impactPhase();
        float end = Math.min(impact, swing.phase());
        float start = Math.max(impact - .10f, swing.phase() - .105f);
        if (start >= end) return;
        float fade = Math.min(1, (impact + .08f - swing.phase()) / .08f);
        var matrix = pose.last();
        Vector3f a = null, b = null;
        for (int i = 0; i <= 10; i++) {
            float t = i / 10f;
            var frame = new PickAnimation(swing.kind(), start + (end - start) * t, swing.side());
            var rig = frame.rig();
            var grip = rig.shoulder(1).add(rig.arm(1));
            var rotation = frame.tool();
            float length = 12.5f - PickAnimation.MAIN_GRIP;
            var c = new Vector3f(3.5f, length, 0).mul(PickAnimation.SCALE).rotate(rotation).add(grip).div(16);
            var d = new Vector3f(3.5f, length - 2 * t, 0).mul(PickAnimation.SCALE).rotate(rotation).add(grip).div(16);
            if (i > 0) {
                int color = Math.round(160 * fade * t) << 24 | 0xfaffff;
                ink.addVertex(matrix, a.x, a.y, a.z).setColor(color);
                ink.addVertex(matrix, b.x, b.y, b.z).setColor(color);
                ink.addVertex(matrix, d.x, d.y, d.z).setColor(color);
                ink.addVertex(matrix, c.x, c.y, c.z).setColor(color);
            }
            a = c;
            b = d;
        }
    }

    private static Vector3f handGrip(PlayerModel<?> model, HumanoidArm arm) {
        var hand = new PoseStack();
        model.translateToHand(arm, hand);
        return palm(hand, arm);
    }

    // Player model coordinates point down (+Y) and forward (-Z). Item models point up.
    private static void renderWatering(AbstractClientPlayer player, Vector3f bucket, Vector3f hand,
                                       ClientShovel.WaterPose frame, PoseStack pose,
                                       MultiBufferSource buffers, int light, float scale, boolean firstPerson) {
        int side = player.getMainArm() == HumanoidArm.RIGHT ? 1 : -1;
        pose.pushPose();
        pose.translate(bucket.x, bucket.y, bucket.z);
        pose.mulPose(Axis.XP.rotationDegrees(180));
        pose.scale(scale, scale, scale);
        // Centre of the crossbar in bucket.json and bucket_full.json.
        pose.translate(0, (8 - 12.6f) / 16, 0);
        wateringPart(ClientShovel.bucketFull(player) ? FILLED : BUCKET, pose, buffers, light);
        pose.popPose();

        // Park the ladle beyond the crossbar until the free hand reaches it.
        var grip = new Vector3f(bucket).add(side * .22f * scale, -.15f * scale, -.065f * scale)
                .lerp(hand, frame.hold());
        pose.pushPose();
        pose.translate(grip.x, grip.y, grip.z);
        pose.mulPose(Axis.XP.rotationDegrees(180));
        // In the view camera the bowl needs to clear the hand's silhouette.
        float yaw = firstPerson ? -38 : 20;
        float pitch = firstPerson ? -22 : -4;
        pose.mulPose(Axis.YP.rotationDegrees(side * (-90 + (yaw + 90) * frame.swing())));
        pose.mulPose(Axis.XP.rotationDegrees(74 + (pitch - 74) * frame.swing()));
        pose.mulPose(Axis.ZP.rotationDegrees(side * 108 * frame.tip()));
        // The bowl is 5.5 px across. Leave clearance inside the 8 px opening.
        float ladleScale = .84f * scale;
        pose.scale(ladleScale, ladleScale, ladleScale);
        pose.translate(0, 0, (8 - 4f) / 16);
        wateringPart(LADLE, pose, buffers, light);
        pose.popPose();
    }

    private static void wateringPart(ModelResourceLocation location, PoseStack pose,
                                     MultiBufferSource buffers, int light) {
        var mc = Minecraft.getInstance();
        mc.getItemRenderer().render(new ItemStack(net.minecraft.world.item.Items.WATER_BUCKET),
                ItemDisplayContext.NONE, false, pose, buffers, light, OverlayTexture.NO_OVERLAY,
                mc.getModelManager().getModel(location));
    }

    private static boolean renderPlantingMaterial(AbstractClientPlayer player, PlayerModel<?> model, PoseStack pose,
                                         MultiBufferSource buffers, int light) {
        var bag = ClientShovel.materialInHand(player);
        if (bag.isEmpty()) return false;
        var arm = player.getMainArm();
        boolean left = arm == HumanoidArm.LEFT;
        pose.pushPose();
        model.translateToHand(arm, pose);
        pose.mulPose(Axis.XP.rotationDegrees(-90));
        pose.mulPose(Axis.YP.rotationDegrees(180));
        pose.translate((left ? -1 : 1) / 16f, .125f, -.625f);
        pose.mulPose(Axis.YP.rotationDegrees(180));
        pose.mulPose(Axis.XP.rotationDegrees(ClientShovel.materialTilt(player)));
        pose.scale(.8f, .8f, .8f);
        Minecraft.getInstance().getItemRenderer().renderStatic(player, bag,
                left ? ItemDisplayContext.THIRD_PERSON_LEFT_HAND : ItemDisplayContext.THIRD_PERSON_RIGHT_HAND,
                left, pose, buffers, player.level(), light, OverlayTexture.NO_OVERLAY, player.getId());
        pose.popPose();
        return true;
    }

    private static void viewArm(PlayerRenderer renderer, AbstractClientPlayer player, PoseStack pose,
                                MultiBufferSource buffers, int light, int side, Vector3f wrist, float width, float reach) {
        var forearm = new Vector3f(wrist).sub(side * .65f, -.64f, -.27f);
        pose.pushPose();
        pose.translate(wrist.x, wrist.y, wrist.z);
        pose.mulPose(new Quaternionf().rotationTo(new Vector3f(0, 1, 0), forearm));
        pose.scale(width, forearm.length() * 16 / reach, width);
        pose.translate(side * (5 + Math.abs(ClientPick.palmOffset(player))) / 16, -(2 + reach) / 16, 0);
        // Vanilla calls setupAnim again here. Don't apply the full-body pose to its view arm.
        viewHand = true;
        try {
            if (side == 1) renderer.renderRightHand(pose, buffers, light, player);
            else renderer.renderLeftHand(pose, buffers, light, player);
        } finally {
            viewHand = false;
        }
        pose.popPose();
    }

    static void firstPerson(RenderHandEvent event, AbstractClientPlayer player, PlayerRenderer renderer,
                            ItemStack item, float amount) {
        if (amount <= 0) return;
        boolean pick = item.is(Xbgd.PICK.get());
        var hand = player.getMainArm();
        int side = hand == HumanoidArm.RIGHT ? 1 : -1;
        var pose = event.getPoseStack();
        var buffers = event.getMultiBufferSource();
        int light = event.getPackedLight();
        if (!pick && ClientShovel.watering(player)) {
            var frame = ClientShovel.waterPose(player);
            float scoop = frame.reach() - frame.swing();
            var bucket = new Vector3f(side * (.45f - .25f * scoop), -.15f, -.84f);
            var free = new Vector3f(side * (-.48f + .53f * scoop + .12f * frame.swing()),
                    -.62f + .59f * frame.reach() - .16f * frame.swing(), -.49f - .45f * frame.reach());
            viewArm(renderer, player, pose, buffers, light, side, bucket, .72f, 9.8f);
            viewArm(renderer, player, pose, buffers, light, -side, free, .72f, 9.8f);
            pose.pushPose();
            pose.mulPose(Axis.ZP.rotationDegrees(180));
            renderWatering(player, bucket.mul(-1, -1, 1), free.mul(-1, -1, 1), frame,
                    pose, buffers, light, .72f * amount, true);
            pose.popPose();
            return;
        }
        if (pick) {
            var swing = ClientPick.sample(player, event.getPartialTick());
            var wrist = swing.wrist(amount);
            viewArm(renderer, player, pose, buffers, light, side, wrist, 1, PickAnimation.REACH);
            pose.pushPose();
            pose.translate(wrist.x, wrist.y, wrist.z);
            pose.mulPose(swing.viewTool());
            float scale = PickAnimation.VIEW_SCALE * amount;
            pose.scale(scale, scale, scale);
            pose.translate(0, (8 - PickAnimation.MAIN_GRIP) / 16, 0);
            render(item, pose, buffers, light);
            pose.popPose();
            return;
        }
        var motion = ClientShovel.sample(player, event.getPartialTick());
        boolean bounce = ClientShovel.bouncing(player);
        float follow = motion.recover();
        float swing = motion.strike();
        float lift = motion.lift();
        var grip = new Vector3f(side * (.42f - .14f * swing - (bounce ? -.05f : .16f) * follow),
                -.34f - .58f * (1 - amount) + .16f * lift + .10f * swing + (bounce ? .16f : .10f) * follow,
                -.77f - .23f * swing);
        viewArm(renderer, player, pose, buffers, light, side, grip, .79f, 9.8f);
        pose.pushPose();
        pose.translate(grip.x, grip.y, grip.z);
        pose.mulPose(Axis.YP.rotationDegrees(side * (24 - 15 * swing + (motion.fill() ? 44 : 16) * follow)));
        pose.mulPose(Axis.XP.rotationDegrees(130 + 28 * lift - 44 * swing + (bounce ? 34 : 16) * follow));
        pose.mulPose(Axis.ZP.rotationDegrees(-side * (20 - 14 * swing + (bounce ? -14 : 9) * follow)));
        float scale = .83f * amount;
        pose.scale(scale, scale, scale);
        pose.translate(0, (8 - 13f) / 16, 0);
        render(item, pose, buffers, light);
        pose.popPose();
    }

    private static Vector3f palm(PoseStack pose, HumanoidArm hand) {
        return pose.last().pose().transformPosition(hand == HumanoidArm.RIGHT ? -.045f : .045f,
                .565f, -.105f, new Vector3f());
    }

    private static void render(ItemStack item, PoseStack pose, MultiBufferSource buffers, int light) {
        var mc = Minecraft.getInstance();
        var model = mc.getModelManager().getModel(item.is(Xbgd.SHOVEL.get()) ? SHOVEL : PICK);
        mc.getItemRenderer().render(item, ItemDisplayContext.NONE, false, pose, buffers, light,
                OverlayTexture.NO_OVERLAY, model);
    }
}
