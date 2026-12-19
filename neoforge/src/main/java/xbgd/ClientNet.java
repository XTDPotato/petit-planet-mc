package xbgd;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemDisplayContext;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.common.NeoForge;

public final class ClientNet {
    private static final Map<Integer, NetCapture.Motion> SWEEPS = new HashMap<>();
    private static final Map<Integer, NetCapture.Inspection> INSPECTIONS = new HashMap<>();
    private static final String INSPECTION = "animation.insect_net.inspect";
    private static final String READY = "animation.insect_net.ready";
    private static final String STOW = "animation.insect_net.stow";
    private static boolean pressed, charging;
    private static long nextReady;
    private static long awaitingSweepUntil;
    private static float sneak, previousSneak;

    static void register() {
        NeoForge.EVENT_BUS.addListener(ClientNet::input);
        NeoForge.EVENT_BUS.addListener(ClientNet::tick);
        NeoForge.EVENT_BUS.addListener(ClientNet::directHand);
        NeoForge.EVENT_BUS.addListener(ClientNet::movement);
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> {
            SWEEPS.clear();
            INSPECTIONS.clear();
            pressed = charging = false;
            awaitingSweepUntil = 0;
            sneak = previousSneak = 0;
        });
    }

    static void sync(NetCapture.Motion motion) {
        SWEEPS.put(motion.player(), motion);
        var player = Minecraft.getInstance().player;
        if (player != null && player.getId() == motion.player()) awaitingSweepUntil = 0;
    }

    static void sync(NetCapture.Inspection inspection) {
        if (inspection.stack().isEmpty()) {
            INSPECTIONS.remove(inspection.player());
            SWEEPS.remove(inspection.player());
        } else {
            INSPECTIONS.put(inspection.player(), inspection);
        }
        var player = Minecraft.getInstance().player;
        if (player != null && player.getId() == inspection.player()) ClientCatchInspection.sync(inspection);
    }

    public static boolean inspecting(AbstractClientPlayer player) {
        return INSPECTIONS.containsKey(player.getId()) && holding(player);
    }

    static boolean movementLocked(LocalPlayer player) {
        if (!holding(player)) return false;
        long now = player.level().getGameTime();
        var motion = SWEEPS.get(player.getId());
        return inspecting(player) || now < awaitingSweepUntil
                || motion != null && now - motion.start() < motion.duration();
    }

    static boolean groundInspection(NetCapture.Inspection inspection) {
        var species = ShoreSpecies.of(inspection.stack());
        return species != null && species.groundInsect();
    }

    private static String inspectionClip(NetCapture.Inspection inspection) {
        return groundInspection(inspection) ? "animation.insect_net.inspect_ground" : INSPECTION;
    }

    public static boolean holding(AbstractClientPlayer player) {
        return player.isAlive() && !player.isSpectator() && !player.isSwimming() && !player.isFallFlying()
                && (ClientShowcase.holdingNet(player) || !ClientShowcase.visible(player)
                && !ClientTongs.equipped(player) && player.getMainHandItem().is(Xbgd.NET.get()));
    }

    static boolean hint(ShoreCrab target) {
        var mc = Minecraft.getInstance();
        var player = mc.player;
        return player != null && mc.screen == null && holding(player) && MealNetwork.clientState.canCatch()
                && !ClientFishing.active() && !movementLocked(player)
                && !ClientParcels.active(player) && NetCapture.canCatchLand(player, target)
                && NetCapture.target(player, player.getViewVector(1)) == target;
    }

    private static boolean canPrepare(Minecraft mc, LocalPlayer player) {
        return player != null && mc.screen == null && holding(player) && !ClientFishing.active()
                && !ClientParcels.active(player) && !movementLocked(player);
    }

    private static void input(InputEvent.InteractionKeyMappingTriggered event) {
        var mc = Minecraft.getInstance();
        var player = mc.player;
        if (player == null || !holding(player) || ClientFishing.active() || ClientParcels.active(player)
                || (!event.isAttack() && !event.isUseItem())) return;
        event.setSwingHand(false);
        event.setCanceled(true);
        if (!event.isAttack() || inspecting(player)) return;
        if (pressed) return;
        pressed = true;
        if (!canPrepare(mc, player)) return;
        charging = true;
        MealNetwork.send(MealNetwork.Action.NET_READY, 2);
        nextReady = player.level().getGameTime() + NetCapture.READY_REFRESH;
    }

    private static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        var level = mc.level;
        if (level != null) SWEEPS.values().removeIf(sweep -> level.getGameTime() - sweep.start() >= sweep.duration()
                || !(level.getEntity(sweep.player()) instanceof AbstractClientPlayer player) || !holding(player));
        if (level != null) INSPECTIONS.values().removeIf(inspection -> level.getGameTime() >= inspection.endAt()
                || !(level.getEntity(inspection.player()) instanceof AbstractClientPlayer player) || !holding(player));
        boolean held = mc.options.keyAttack.isDown();
        if (!held) pressed = false;
        boolean ready = canPrepare(mc, mc.player);
        if (charging) {
            if (!ready) {
                charging = false;
                if (mc.getConnection() != null) MealNetwork.send(MealNetwork.Action.NET_READY, 0);
            } else if (held) {
                long now = level.getGameTime();
                if (now >= nextReady) {
                    MealNetwork.send(MealNetwork.Action.NET_READY, 1);
                    nextReady = now + NetCapture.READY_REFRESH;
                }
            } else {
                charging = false;
                awaitingSweepUntil = level.getGameTime() + NetCapture.STRIKE;
                MealNetwork.send(MealNetwork.Action.NET_SWEEP, 0);
            }
        }
        previousSneak = sneak;
        sneak = Math.clamp(sneak + (ready && (charging || mc.options.keyShift.isDown()) ? .25f : -.25f), 0, 1);
    }

    private static float rotation(AbstractClientPlayer player, String bone, float partial, int axis) {
        var inspection = INSPECTIONS.get(player.getId());
        if (inspection == null) return sweepRotation(player, bone, partial, axis);
        float phase = phase(player, inspection, partial);
        float animated = CreatureClips.rotation(inspectionClip(inspection), bone, phase, axis);
        float enter = MealArt.smooth(phase * NetCapture.DIALOG_AT / 5);
        float pose = Mth.lerp(enter, sweepRotation(player, bone, partial, axis), animated);
        return Mth.lerp(exit(player, inspection, partial), pose,
                CreatureClips.rotation("animation.insect_net.idle", bone, 0, axis));
    }

    private static float sweepRotation(AbstractClientPlayer player, String bone, float partial, int axis) {
        var motion = SWEEPS.get(player.getId());
        float phase = sweepPhase(player, motion, partial);
        float swing = CreatureClips.rotation(sweepClip(motion), bone, phase, axis);
        float stow = stowPhase(player, motion, partial);
        if (stow > 0) swing = Mth.lerp(MealArt.smooth(stow * 8), swing, CreatureClips.rotation(STOW, bone, stow, axis));
        float blend = sneakBlend(player, motion, phase, partial);
        if (stow > 0) blend *= MealArt.smooth((stow - .86f) / .14f);
        return Mth.lerp(blend, swing, CreatureClips.rotation(READY, bone, 0, axis));
    }

    private static float sneakBlend(AbstractClientPlayer player, NetCapture.Motion motion, float phase, float partial) {
        float crouch = player == Minecraft.getInstance().player ? MealArt.smooth(Mth.lerp(partial, previousSneak, sneak))
                : player.isShiftKeyDown() ? 1 : 0;
        return motion == null ? crouch : crouch * MealArt.smooth((phase - .8f) / .2f);
    }

    private static String sweepClip(NetCapture.Motion motion) {
        return "animation.insect_net." + (motion == null ? "idle" : motion.high() ? "meteor" : "air");
    }

    private static float sweepPhase(AbstractClientPlayer player, NetCapture.Motion motion, float partial) {
        return motion == null ? 0 : (player.level().getGameTime() - motion.start() + partial) / NetCapture.END;
    }

    private static float stowPhase(AbstractClientPlayer player, NetCapture.Motion motion, float partial) {
        if (motion == null || motion.specimen().isEmpty()) return 0;
        float elapsed = player.level().getGameTime() - motion.start() + partial - NetCapture.STRIKE;
        return Math.clamp(elapsed / (NetCapture.STOW_END - NetCapture.STRIKE), 0, 1);
    }

    private static float phase(AbstractClientPlayer player, NetCapture.Inspection inspection, float partial) {
        return (player.level().getGameTime() - inspection.start() + partial) / NetCapture.DIALOG_AT;
    }

    private static float exit(AbstractClientPlayer player, NetCapture.Inspection inspection, float partial) {
        return inspection.finishAt() == 0 ? 0
                : MealArt.smooth((player.level().getGameTime() - inspection.finishAt() + partial) / NetCapture.EXIT);
    }

    private static void movement(MovementInputUpdateEvent event) {
        if (!(event.getEntity() instanceof LocalPlayer player)) return;
        var input = event.getInput();
        if (movementLocked(player)) {
            input.forwardImpulse = input.leftImpulse = 0;
            input.up = input.down = input.left = input.right = input.jumping = input.shiftKeyDown = false;
            player.setSprinting(false);
        } else {
            var mc = Minecraft.getInstance();
            if (!charging || !mc.options.keyAttack.isDown() || !canPrepare(mc, player)) return;
            // Vanilla already slows crouched movement; don't apply both multipliers.
            if (!player.isMovingSlowly() && !input.shiftKeyDown) {
                input.forwardImpulse *= .35f;
                input.leftImpulse *= .35f;
            }
            player.setSprinting(false);
        }
    }

    public static void pose(AbstractClientPlayer player, PlayerModel<?> model, float raised) {
        boolean right = player.getMainArm() == HumanoidArm.RIGHT;
        float partial = Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false);
        var arm = right ? model.rightArm : model.leftArm;
        var free = right ? model.leftArm : model.rightArm;
        float sign = right ? 1 : -1;
        arm.xRot = Mth.lerp(raised, arm.xRot, rotation(player, "net_arm", partial, 0) * Mth.DEG_TO_RAD);
        arm.yRot = Mth.lerp(raised, arm.yRot, sign * rotation(player, "net_arm", partial, 1) * Mth.DEG_TO_RAD);
        arm.zRot = Mth.lerp(raised, arm.zRot, sign * rotation(player, "net_arm", partial, 2) * Mth.DEG_TO_RAD);
        if (inspecting(player)) {
            applyPose(player, free, "free_arm", sign, partial);
            applyPose(player, model.head, "head", sign, partial);
            model.hat.copyFrom(model.head);
        } else if (SWEEPS.containsKey(player.getId())) {
            addSweepPose(player, free, "free_arm", sign, partial, raised);
            addSweepPose(player, model.body, "body", sign, partial, raised);
            addSweepPose(player, model.head, "head", sign, partial, raised);
            addSweepPose(player, right ? model.rightLeg : model.leftLeg, "lead_leg", sign, partial, raised);
            addSweepPose(player, right ? model.leftLeg : model.rightLeg, "trail_leg", sign, partial, raised);
            model.hat.copyFrom(model.head);
            model.jacket.copyFrom(model.body);
            model.rightPants.copyFrom(model.rightLeg);
            model.leftPants.copyFrom(model.leftLeg);
        }
        model.rightSleeve.copyFrom(model.rightArm);
        model.leftSleeve.copyFrom(model.leftArm);
    }

    private static void addSweepPose(AbstractClientPlayer player, ModelPart part, String bone,
                                     float sign, float partial, float amount) {
        var motion = SWEEPS.get(player.getId());
        float phase = sweepPhase(player, motion, partial);
        String clip = bone.equals("free_arm") ? sweepClip(motion) : "animation.insect_net.follow_through";
        float weight = amount * Mth.DEG_TO_RAD;
        float stow = stowPhase(player, motion, partial);
        float mix = MealArt.smooth(stow * 8);
        part.xRot += Mth.lerp(mix, CreatureClips.rotation(clip, bone, phase, 0),
                CreatureClips.rotation(STOW, bone, stow, 0)) * weight;
        part.yRot += Mth.lerp(mix, CreatureClips.rotation(clip, bone, phase, 1),
                CreatureClips.rotation(STOW, bone, stow, 1)) * weight * sign;
        if (!bone.equals("body") && !bone.equals("head"))
            part.zRot += Mth.lerp(mix, CreatureClips.rotation(clip, bone, phase, 2),
                    CreatureClips.rotation(STOW, bone, stow, 2)) * weight * sign;
    }

    private static void applyPose(AbstractClientPlayer player, ModelPart part, String bone, float sign, float partial) {
        part.xRot = rotation(player, bone, partial, 0) * Mth.DEG_TO_RAD;
        part.yRot = rotation(player, bone, partial, 1) * Mth.DEG_TO_RAD * sign;
        part.zRot = rotation(player, bone, partial, 2) * Mth.DEG_TO_RAD * sign;
    }

    public static void thirdPerson(AbstractClientPlayer player, PlayerRenderer renderer, PoseStack pose,
                            MultiBufferSource buffers, int light, float amount) {
        if (amount <= 0) return;
        var hand = player.getMainArm();
        boolean left = hand == HumanoidArm.LEFT;
        var inspection = INSPECTIONS.get(player.getId());
        float partial = Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false);
        if (inspection != null) {
            renderSpecimen(player, renderer, pose, buffers, light, inspection, partial, hand.getOpposite());
            float stow = CreatureClips.position(inspectionClip(inspection), "net", phase(player, inspection, partial), 0);
            amount *= Mth.lerp(exit(player, inspection, partial), 1 - stow, 1);
            if (amount < .01f) return;
        } else {
            renderStowedSpecimen(player, renderer, pose, buffers, light, partial);
        }
        pose.pushPose();
        renderer.getModel().translateToHand(hand, pose);
        pose.mulPose(Axis.XP.rotationDegrees(-90));
        pose.mulPose(Axis.YP.rotationDegrees(180));
        pose.translate((left ? -1 : 1) / 16f, .125, -.625);
        pose.scale(amount, amount, amount);
        Minecraft.getInstance().getItemRenderer().renderStatic(player, Xbgd.NET.get().getDefaultInstance(),
                left ? ItemDisplayContext.THIRD_PERSON_LEFT_HAND : ItemDisplayContext.THIRD_PERSON_RIGHT_HAND,
                left, pose, buffers, player.level(), light, OverlayTexture.NO_OVERLAY, player.getId());
        pose.popPose();
    }

    private static void renderStowedSpecimen(AbstractClientPlayer player, PlayerRenderer renderer, PoseStack pose,
                                             MultiBufferSource buffers, int light, float partial) {
        var motion = SWEEPS.get(player.getId());
        float phase = stowPhase(player, motion, partial);
        if (phase <= 0 || phase >= .91f) return;
        var model = renderer.getModel();
        var reference = new PoseStack();
        model.body.translateAndRotate(reference);
        pose.pushPose();
        var point = reference.last().pose().transformPosition(
                CreatureClips.position(STOW, "specimen", phase, 0) / 16,
                CreatureClips.position(STOW, "specimen", phase, 1) / 16,
                CreatureClips.position(STOW, "specimen", phase, 2) / 16, new org.joml.Vector3f());
        if (phase > .62f) {
            reference.setIdentity();
            model.rightLeg.translateAndRotate(reference);
            var pocket = reference.last().pose().transformPosition(0, 2.5f / 16, -2.15f / 16,
                    new org.joml.Vector3f());
            point.lerp(pocket, MealArt.smooth((phase - .62f) / .25f));
        }
        pose.translate(point.x, point.y, point.z);
        pose.mulPose(Axis.XP.rotationDegrees(CreatureClips.rotation(STOW, "specimen", phase, 0)));
        float size = .42f * MealArt.smooth(phase / .13f) * (1 - MealArt.smooth((phase - .82f) / .09f));
        pose.scale(size, size, size);
        var species = ShoreSpecies.of(motion.specimen());
        if (species != null && LandCreatureModel.hasModel(species)) {
            LandCreatureModel.render(species, pose, buffers, light, phase * 22, 0, true, false);
        } else {
            Minecraft.getInstance().getItemRenderer().renderStatic(motion.specimen(), ItemDisplayContext.NONE,
                    light, OverlayTexture.NO_OVERLAY, pose, buffers, player.level(), player.getId());
        }
        pose.popPose();
    }

    private static void renderSpecimen(AbstractClientPlayer player, PlayerRenderer renderer, PoseStack pose,
                                       MultiBufferSource buffers, int light, NetCapture.Inspection inspection,
                                       float partial, HumanoidArm freeHand) {
        float phase = phase(player, inspection, partial);
        String clip = inspectionClip(inspection);
        boolean ground = groundInspection(inspection);
        float show = CreatureClips.position(clip, "specimen", phase, 0);
        float size = show * (1 - exit(player, inspection, partial));
        if (size <= .01f) return;
        var grip = new PoseStack();
        renderer.getModel().translateToHand(freeHand, grip);
        var p = grip.last().pose().transformPosition(0, .67f, 0, new org.joml.Vector3f());
        pose.pushPose();
        pose.translate(p.x, p.y - (ground ? .052f : .087f), p.z - (ground ? .035f : .07f));
        pose.mulPose(Axis.ZP.rotationDegrees(freeHand == HumanoidArm.LEFT ? 162 : 198));
        pose.mulPose(Axis.XP.rotationDegrees(ground ? 22 : 55));
        if (ground) pose.mulPose(Axis.YP.rotationDegrees(freeHand == HumanoidArm.LEFT ? 32 : -32));
        float displayScale = size * (ground ? .48f : 1);
        pose.scale(displayScale, displayScale, displayScale);
        var species = ShoreSpecies.of(inspection.stack());
        if (species != null && LandCreatureModel.hasModel(species)) {
            float age = phase * NetCapture.DIALOG_AT;
            LandCreatureModel.render(species, pose, buffers, light, age * .67f, 0, true, false);
        } else {
            Minecraft.getInstance().getItemRenderer().renderStatic(inspection.stack(), ItemDisplayContext.NONE,
                    light, OverlayTexture.NO_OVERLAY, pose, buffers, player.level(), player.getId());
        }
        pose.popPose();
    }

    private static void directHand(RenderHandEvent event) {
        var mc = Minecraft.getInstance();
        var player = mc.player;
        if (player == null || player.isInvisible() || ClientParcels.active(player)
                || ClientShowcase.visible(player) || !holding(player)) return;
        event.setCanceled(true);
        if (event.getHand() == InteractionHand.MAIN_HAND) firstPerson(event, player, 1);
    }

    static void firstPerson(RenderHandEvent event, AbstractClientPlayer player, float amount) {
        boolean left = player.getMainArm() == HumanoidArm.LEFT;
        int side = left ? -1 : 1;
        float raised = Math.clamp(amount, 0, 1.12f);
        var motion = SWEEPS.get(player.getId());
        String clip = sweepClip(motion);
        float partial = event.getPartialTick();
        float phase = sweepPhase(player, motion, partial);
        float blend = sneakBlend(player, motion, phase, partial);
        float swingX = firstPersonOffset(clip, phase, blend, 0);
        float swingY = firstPersonOffset(clip, phase, blend, 1);
        float swingZ = firstPersonOffset(clip, phase, blend, 2);
        float pitch = Mth.lerp(blend, CreatureClips.rotation(clip, "first_person", phase, 0),
                CreatureClips.rotation(READY, "first_person", 0, 0));
        float stow = stowPhase(player, motion, partial);
        if (stow > 0) {
            float mix = MealArt.smooth(stow * 8);
            swingX = Mth.lerp(mix, swingX, CreatureClips.position(STOW, "first_person", stow, 0) / 16);
            swingY = Mth.lerp(mix, swingY, CreatureClips.position(STOW, "first_person", stow, 1) / 16);
            swingZ = Mth.lerp(mix, swingZ, CreatureClips.position(STOW, "first_person", stow, 2) / 16);
            pitch = Mth.lerp(mix, pitch, CreatureClips.rotation(STOW, "first_person", stow, 0));
        }
        var pose = event.getPoseStack();
        var buffers = event.getMultiBufferSource();
        int light = event.getPackedLight();
        var itemRenderer = Minecraft.getInstance().getItemRenderer();
        var net = Xbgd.NET.get().getDefaultInstance();
        var view = left ? ItemDisplayContext.FIRST_PERSON_LEFT_HAND : ItemDisplayContext.FIRST_PERSON_RIGHT_HAND;
        float lowered = 1 - raised;
        pose.pushPose();
        pose.translate(side * (.494 + swingX), -.58 - .60 * event.getEquipProgress()
                - .48 * lowered + swingY, -.83 + swingZ);
        pose.mulPose(Axis.YP.rotationDegrees(side * (-12 - 20 * lowered)));
        if (raised > .01f) {
            pose.mulPose(Axis.XP.rotationDegrees(pitch));
            float size = MealArt.smooth(raised / .32f);
            pose.scale(size, size, size);
            itemRenderer.renderStatic(player, net, view,
                    left, pose, buffers, player.level(), light, OverlayTexture.NO_OVERLAY, player.getId());
        }
        pose.popPose();
    }

    private static float firstPersonOffset(String clip, float phase, float blend, int axis) {
        return Mth.lerp(blend, CreatureClips.position(clip, "first_person", phase, axis),
                CreatureClips.position(READY, "first_person", 0, axis)) / 16;
    }
}
