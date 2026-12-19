package xbgd;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.Map;

public final class ClientTongs {
    private static final ModelResourceLocation HINGE = model("sea_tongs_hinge");
    private static final ModelResourceLocation LEFT_JAW = model("sea_tongs_left_jaw");
    private static final ModelResourceLocation RIGHT_JAW = model("sea_tongs_right_jaw");
    private static final ModelResourceLocation CRAB = model("shore_crab_specimen_held");
    private static CrabModel catchCrab;
    private static final int DRAW_TICKS = 7;
    private static final Map<Integer, TongsMotion> motions = new HashMap<>();
    private static final Map<Integer, Integer> equippedSlots = new HashMap<>();
    private static final Map<AbstractClientPlayer, Draw> draws = new HashMap<>();
    private static TongsMotion predicted;
    private static boolean charging;
    private static boolean attackConsumed;
    private static ShoreCrab catchHint;

    private record Draw(boolean equipped, float from, long start) {
        float raised(double now) {
            float progress = (float) (now - start) / (equipped ? DRAW_TICKS : BackpackTools.TONGS_HOLSTER_TICKS);
            return Mth.lerp(MealArt.smooth(progress), from, equipped ? 1 : 0);
        }
    }

    private static ModelResourceLocation model(String name) {
        return ModelResourceLocation.standalone(Xbgd.id("item/" + name));
    }

    static void register(IEventBus bus) {
        bus.addListener((ModelEvent.RegisterAdditional event) -> {
            for (var id : new ModelResourceLocation[]{HINGE, LEFT_JAW, RIGHT_JAW, CRAB}) event.register(id);
        });
        NeoForge.EVENT_BUS.addListener(ClientTongs::attack);
        NeoForge.EVENT_BUS.addListener(ClientTongs::tick);
        NeoForge.EVENT_BUS.addListener(ClientTongs::movement);
        NeoForge.EVENT_BUS.addListener(ClientTongs::firstPerson);
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> {
            motions.clear();
            equippedSlots.clear();
            draws.clear();
            predicted = null;
            charging = attackConsumed = false;
            catchHint = null;
        });
    }

    static void sync(MealNetwork.TongsSnapshot snapshot) {
        var mc = Minecraft.getInstance();
        var player = mc.player;
        if (snapshot.toolSlot() == 0) equippedSlots.remove(snapshot.playerId());
        else {
            if (equippedSlots.put(snapshot.playerId(), snapshot.toolSlot()) == null)
                ClientShowcase.finishHolster(snapshot.playerId());
        }
        if (mc.level != null && mc.level.getEntity(snapshot.playerId()) instanceof AbstractClientPlayer target) {
            updateDraw(target, snapshot.time());
        }
        if (snapshot.motion() == null) motions.remove(snapshot.playerId());
        else motions.put(snapshot.playerId(), snapshot.motion());
        if (player == null || player.getId() != snapshot.playerId()) return;
        var confirmed = snapshot.motion();
        ClientCatchInspection.sync(confirmed);
        if (confirmed == null || confirmed.inspecting()) {
            predicted = null;
        } else if (predicted != null && predicted.released() && confirmed.released()) {
            // Preserve the locally played windup when the server confirms the catch.
            predicted = new TongsMotion(predicted.ready(), predicted.release(), confirmed.caughtSize(),
                    confirmed.caughtVariant(), confirmed.caughtSpecies());
        }
    }

    static void finishHolster(int playerId) {
        draws.entrySet().removeIf(entry -> entry.getKey().getId() == playerId && !entry.getValue().equipped());
    }

    public static boolean equipped(AbstractClientPlayer player) {
        return player.isAlive() && !player.isSpectator() && !player.isFallFlying() && !player.isSwimming()
                && equippedSlot(player) != 0;
    }

    static int equippedSlot(AbstractClientPlayer player) {
        return equippedSlots.getOrDefault(player.getId(), 0);
    }

    private static TongsMotion motion(AbstractClientPlayer player) {
        if (player == Minecraft.getInstance().player && predicted != null) return predicted;
        return motions.get(player.getId());
    }

    static boolean movementLocked(AbstractClientPlayer player) {
        if (ClientExhaustion.movementLocked(player)) return true;
        TongsMotion motion = motion(player);
        return motion != null && motion.released() && player.level().getGameTime() < motion.endAt();
    }

    private static void attack(InputEvent.InteractionKeyMappingTriggered event) {
        var mc = Minecraft.getInstance();
        var player = mc.player;
        if (player == null || ClientParcels.active(player) || ClientShowcase.visible(player)
                || (!showsTongs(player) && !movementLocked(player))) return;
        event.setSwingHand(false);
        event.setCanceled(true);
        if (!event.isAttack()) return;
        if (!attackConsumed && equipped(player) && motion(player) == null) {
            if (MealNetwork.clientState.canCatch()) {
                charging = true;
                predicted = new TongsMotion(player.level().getGameTime());
            }
            MealNetwork.send(MealNetwork.Action.READY, 0);
        }
        attackConsumed = true;
    }

    private static void tick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        var player = mc.player;
        if (player == null || !player.isAlive()) {
            charging = attackConsumed = false;
            predicted = null;
            catchHint = null;
            if (player == null) {
                draws.clear();
                equippedSlots.clear();
            }
            return;
        }
        long now = player.level().getGameTime();
        draws.keySet().removeIf(other -> other.isRemoved() || other.level() != player.level());
        for (var other : player.level().players()) {
            if (other instanceof AbstractClientPlayer clientPlayer) updateDraw(clientPlayer, now);
        }
        if (player.tickCount % 100 == 0) {
            motions.keySet().removeIf(id -> player.level().getEntity(id) == null);
            equippedSlots.keySet().removeIf(id -> player.level().getEntity(id) == null);
        }
        boolean held = mc.options.keyAttack.isDown();
        if (!held) attackConsumed = false;
        if (charging && (mc.screen != null || !equipped(player) || !held)) {
            charging = false;
            if (mc.screen == null && equipped(player)) {
                TongsMotion current = motion(player);
                if (current != null && !current.released()) {
                    predicted = current.releaseAt(now);
                    MealNetwork.send(MealNetwork.Action.RELEASE, catchHint == null ? -1 : catchHint.getId());
                }
            } else {
                predicted = null;
                MealNetwork.send(MealNetwork.Action.CANCEL, 0);
            }
        }
        TongsMotion gesture = motion(player);
        if (mc.screen != null || !equipped(player) || ClientExhaustion.movementLocked(player)
                || !MealNetwork.clientState.canCatch() || ClientShowcase.visible(player) || ClientParcels.active(player)) {
            catchHint = null;
        } else if (gesture == null || !gesture.released()) {
            catchHint = ShoreCapture.findTarget(player);
        } else if (gesture.caughtSize() != TongsMotion.NO_RESULT || catchHint != null && !ShoreCapture.reachable(player, catchHint)) {
            catchHint = null;
        }
    }

    private static void updateDraw(AbstractClientPlayer player, long now) {
        boolean equipped = equipped(player);
        Draw draw = draws.get(player);
        if (draw == null) {
            if (equipped) draws.put(player, new Draw(true, 0, now));
        } else if (draw.equipped() != equipped) {
            if (equipped || (player.isAlive() && !player.isSpectator() && !player.isSwimming() && !player.isFallFlying())) {
                draws.put(player, new Draw(equipped, draw.raised(now), now));
            } else {
                draws.remove(player);
            }
        } else if (!equipped && now >= draw.start() + BackpackTools.TONGS_HOLSTER_TICKS) {
            draws.remove(player);
        }
    }

    static boolean showsCatchHint(ShoreCrab crab) {
        return !ClientFishing.active() && catchHint == crab && crab.isAlive() && !Minecraft.getInstance().options.hideGui;
    }

    public static boolean showsTongs(AbstractClientPlayer player) {
        return equipped(player) || raised(player, 0) > 0;
    }

    static float raised(AbstractClientPlayer player, float partial) {
        Draw draw = draws.get(player);
        return draw == null ? (equipped(player) ? 1 : 0) : draw.raised(player.level().getGameTime() + partial);
    }

    private static void movement(MovementInputUpdateEvent event) {
        if (!(event.getEntity() instanceof AbstractClientPlayer player) || !movementLocked(player)) return;
        var input = event.getInput();
        input.forwardImpulse = input.leftImpulse = 0;
        input.up = input.down = input.left = input.right = input.jumping = input.shiftKeyDown = false;
        player.setSprinting(false);
        if (player.onGround()) {
            var velocity = player.getDeltaMovement();
            player.setDeltaMovement(0, velocity.y, 0);
        }
    }

    private static TongsClips.Sample sample(AbstractClientPlayer player, boolean first, float partial) {
        TongsMotion motion = motion(player);
        double now = player.level().getGameTime() + partial;
        if (motion != null && motion.released() && now >= motion.endAt()) motion = null;
        return TongsClips.sample(player.getSkin().model(), first, motion, now);
    }

    public static boolean inspecting(AbstractClientPlayer player) {
        var motion = motion(player);
        return motion != null && motion.inspecting() && player.level().getGameTime() < motion.endAt();
    }

    public static void posePlayer(AbstractClientPlayer player, PlayerModel<?> model) {
        float partial = Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false);
        var sample = sample(player, false, partial).drawPose(raised(player, partial));
        poseArms(model, sample, model.crouching);
        float lean = -sample.at(12) * Mth.DEG_TO_RAD;
        poseTorsoPart(model.body, lean, model.crouching);
        if (inspecting(player)) {
            float time = sample.catchPose().ticks();
            model.head.xRot = Mth.lerp(MealArt.smooth((time - 6) / 18), model.head.xRot, 0.07f);
        }
        poseTorsoPart(model.head, lean, model.crouching);
        model.jacket.copyFrom(model.body);
        model.hat.copyFrom(model.head);
    }

    private static void poseTorsoPart(ModelPart part, float lean, boolean crouching) {
        part.y = 12 - 12 * Mth.cos(lean) + (crouching ? 3.2f : 0);
        part.z = -12 * Mth.sin(lean);
        part.xRot += lean;
    }

    private static void poseArms(PlayerModel<?> model, TongsClips.Sample sample, boolean crouching) {
        float lean = -sample.at(12) * Mth.DEG_TO_RAD;
        setArm(model.rightArm, sample, 0, -5, lean, crouching);
        setArm(model.leftArm, sample, 3, 5, lean, crouching);
        model.rightSleeve.copyFrom(model.rightArm);
        model.leftSleeve.copyFrom(model.leftArm);
    }

    private static void setArm(ModelPart part, TongsClips.Sample sample, int track, int side, float lean, boolean crouching) {
        part.x = side;
        part.y = 12 - 10 * Mth.cos(lean) + (crouching ? 3.2f : 0);
        part.z = -10 * Mth.sin(lean);
        var rotation = new Quaternionf().rotationX(lean)
                .rotateZYX(sample.at(track + 2) * Mth.DEG_TO_RAD,
                        -sample.at(track + 1) * Mth.DEG_TO_RAD, -sample.at(track) * Mth.DEG_TO_RAD)
                .getEulerAnglesZYX(new Vector3f());
        part.xRot = rotation.x;
        part.yRot = rotation.y;
        part.zRot = rotation.z;
    }

    private static void firstPerson(RenderHandEvent event) {
        Minecraft mc = Minecraft.getInstance();
        var player = mc.player;
        if (player == null || ClientParcels.active(player) || ClientShowcase.visible(player)
                || !showsTongs(player) || player.isInvisible()) return;
        event.setCanceled(true);
        if (event.getHand() != InteractionHand.MAIN_HAND) return;
        if (!(mc.getEntityRenderDispatcher().getRenderer(player) instanceof PlayerRenderer renderer)) return;
        var model = renderer.getModel();
        float partial = event.getPartialTick();
        float raised = raised(player, partial);
        var sample = sample(player, true, partial);
        PoseStack pose = event.getPoseStack();
        var buffers = event.getMultiBufferSource();
        int light = event.getPackedLight();
        pose.pushPose();
        pose.mulPose(Axis.XP.rotationDegrees(9 * sample.catchPose().pocketPose()));
        pose.translate(0.13 * (1 - raised), -0.63 - 0.66 * (1 - raised), -0.72);
        pose.mulPose(Axis.XP.rotationDegrees(12 - 35 * (1 - raised)));
        pose.mulPose(Axis.ZP.rotationDegrees(180));
        drawFirstPersonArm(player, model.rightArm, model.rightSleeve, PlayerModelPart.RIGHT_SLEEVE, sample, 0, -5,
                partial, pose, buffers, light);
        drawFirstPersonArm(player, model.leftArm, model.leftSleeve, PlayerModelPart.LEFT_SLEEVE, sample, 3, 5,
                partial, pose, buffers, light);
        if (raised > 0) renderTongs(sample, false, MealArt.smooth(raised / .24f), pose, buffers, light, null);
        renderCatch(sample, false, pose, buffers, light);
        pose.popPose();
    }

    private static void drawFirstPersonArm(AbstractClientPlayer player, ModelPart arm, ModelPart sleeve,
                                          PlayerModelPart layer, TongsClips.Sample sample, int track, int side,
                                          float partial, PoseStack pose, MultiBufferSource buffers, int light) {
        var armPose = arm.storePose();
        var sleevePose = sleeve.storePose();
        boolean armVisible = arm.visible;
        boolean sleeveVisible = sleeve.visible;
        var skin = player.getSkin().texture();
        try {
            setArm(arm, sample, track, side, -sample.at(12) * Mth.DEG_TO_RAD, false);
            if (track == 3 && ClientExhaustion.active(player, partial))
                ClientExhaustion.poseFreeArm(player, arm, partial);
            sleeve.copyFrom(arm);
            arm.visible = true;
            sleeve.visible = player.isModelPartShown(layer);
            arm.render(pose, buffers.getBuffer(RenderType.entitySolid(skin)), light, OverlayTexture.NO_OVERLAY);
            sleeve.render(pose, buffers.getBuffer(RenderType.entityTranslucent(skin)), light, OverlayTexture.NO_OVERLAY);
        } finally {
            arm.loadPose(armPose);
            sleeve.loadPose(sleevePose);
            arm.visible = armVisible;
            sleeve.visible = sleeveVisible;
        }
    }

    public static void thirdPerson(AbstractClientPlayer player, PoseStack pose, MultiBufferSource buffers, int light) {
        float partial = Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false);
        float raised = raised(player, partial);
        if (raised <= 0) return;
        var sample = sample(player, false, partial).drawPose(raised);
        ModelPart arm = ClientKnockdown.active(player)
                && Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(player) instanceof PlayerRenderer renderer
                ? renderer.getModel().rightArm : null;
        renderTongs(sample, player.isCrouching(), raised, pose, buffers, light, arm);
        renderCatch(sample, player.isCrouching(), pose, buffers, light);
    }

    private static void renderTongs(TongsClips.Sample sample, boolean crouching, float raised,
                                    PoseStack pose, MultiBufferSource buffers, int light, ModelPart arm) {
        pose.pushPose();
        if (arm != null) arm.translateAndRotate(pose);
        else armTransform(pose, sample, crouching, -5, 0);
        gripTransform(pose, sample, raised);
        pose.scale(raised, raised, raised);
        ItemStack stack = new ItemStack(Xbgd.TONGS.get());
        renderPart(stack, HINGE, pose, buffers, light);
        drawJaw(stack, LEFT_JAW, sample.at(17), pose, buffers, light);
        drawJaw(stack, RIGHT_JAW, -sample.at(17), pose, buffers, light);
        pose.popPose();
    }

    private static void renderCatch(TongsClips.Sample sample, boolean crouching,
                                    PoseStack pose, MultiBufferSource buffers, int light) {
        var caught = sample.catchPose();
        if (caught.scale() <= 0) return;
        var position = new Vector3f();
        var rotation = new Quaternionf();
        if (caught.toHand() < 1) {
            var jaws = jawsPose(sample, crouching).last().pose();
            jaws.getTranslation(position);
            jaws.getNormalizedRotation(rotation);
        }
        if (caught.toHand() > 0) {
            var hand = new PoseStack();
            armTransform(hand, sample, crouching, 5, 3);
            hand.translate(0.5 / 16, 9 / 16.0, -1.3 / 16);
            hand.mulPose(Axis.ZP.rotationDegrees(180));
            hand.mulPose(Axis.XP.rotationDegrees(25));
            var handPose = hand.last().pose();
            position.lerp(handPose.getTranslation(new Vector3f()), caught.toHand());
            rotation.slerp(handPose.getNormalizedRotation(new Quaternionf()), caught.toHand());
        }
        pose.pushPose();
        pose.translate(position.x, position.y - caught.airHeight(), position.z);
        pose.mulPose(rotation);
        if (caught.airSpin() != 0) pose.mulPose(Axis.ZP.rotationDegrees(caught.airSpin()));
        float scale = caught.scale();
        pose.scale(scale, scale, scale);
        if (caught.species() != null) {
            pose.scale(.35f, .35f, .35f);
            if (LandCreatureModel.hasModel(caught.species())) {
                LandCreatureModel.render(caught.species(), pose, buffers, light, caught.ticks(), .25f, false, false);
            } else {
                var mc = Minecraft.getInstance();
                mc.getItemRenderer().renderStatic(new ItemStack(caught.species().item.get()), ItemDisplayContext.NONE,
                        light, OverlayTexture.NO_OVERLAY, pose, buffers, mc.level, 0);
            }
        } else if (caught.variant()) {
            if (catchCrab == null) catchCrab = new CrabModel();
            pose.scale(CrabModel.VARIANT_SCALE, CrabModel.VARIANT_SCALE, CrabModel.VARIANT_SCALE);
            catchCrab.renderCaughtVariant(caught.ticks(), pose, buffers, light);
        } else {
            renderPart(new ItemStack(Xbgd.SPECIMEN.get()), CRAB, pose, buffers, light);
        }
        pose.popPose();
    }

    private static PoseStack jawsPose(TongsClips.Sample sample, boolean crouching) {
        var pose = new PoseStack();
        armTransform(pose, sample, crouching, -5, 0);
        gripTransform(pose, sample, 1);
        pose.translate(0, 10.55 / 16, 0);
        return pose;
    }

    static Vec3 inspectionSpecimen(AbstractClientPlayer player, Vec3 base, float partial) {
        var sample = sample(player, false, partial);
        var tip = jawsPose(sample, player.isCrouching()).last().pose().getTranslation(new Vector3f());
        float yaw = Mth.rotLerp(partial, player.yBodyRotO, player.yBodyRot);
        var forward = Vec3.directionFromRotation(0, yaw);
        var side = new Vec3(forward.z, 0, -forward.x);
        // LivingEntityRenderer flips the model axes and sets its origin above the feet.
        return base.add(side.scale(tip.x).add(forward.scale(-tip.z))
                .add(0, 1.501 - tip.y + sample.catchPose().airHeight(), 0).scale(player.getScale()));
    }

    private static void gripTransform(PoseStack pose, TongsClips.Sample sample, float raised) {
        pose.translate((-1 - sample.at(9)) / 16, (7 - sample.at(10)) / 16, (1 + sample.at(11)) / 16);
        applyRotation(pose, sample, 6);
        pose.mulPose(Axis.XP.rotationDegrees(-45 * (1 - raised)));
        pose.mulPose(Axis.ZP.rotationDegrees(180));
    }

    private static void armTransform(PoseStack pose, TongsClips.Sample sample, boolean crouching, int side, int track) {
        pose.translate(0, (12 + (crouching ? 3.2 : 0)) / 16, 0);
        pose.mulPose(Axis.XP.rotationDegrees(-sample.at(12)));
        pose.translate(side / 16.0, -10 / 16.0, 0);
        applyRotation(pose, sample, track);
    }

    private static void applyRotation(PoseStack pose, TongsClips.Sample sample, int track) {
        pose.mulPose(Axis.ZP.rotationDegrees(sample.at(track + 2)));
        pose.mulPose(Axis.YP.rotationDegrees(-sample.at(track + 1)));
        pose.mulPose(Axis.XP.rotationDegrees(-sample.at(track)));
    }

    private static void drawJaw(ItemStack stack, ModelResourceLocation model, float angle, PoseStack pose,
                                MultiBufferSource buffers, int light) {
        pose.pushPose();
        pose.translate(0, 3.1 / 16, 0);
        pose.mulPose(Axis.ZP.rotationDegrees(angle));
        pose.translate(0, -3.1 / 16, 0);
        renderPart(stack, model, pose, buffers, light);
        pose.popPose();
    }

    private static void renderPart(ItemStack stack, ModelResourceLocation model, PoseStack pose,
                                   MultiBufferSource buffers, int light) {
        Minecraft mc = Minecraft.getInstance();
        mc.getItemRenderer().render(stack, ItemDisplayContext.NONE, false, pose, buffers, light,
                OverlayTexture.NO_OVERLAY, mc.getModelManager().getModel(model));
    }
}
