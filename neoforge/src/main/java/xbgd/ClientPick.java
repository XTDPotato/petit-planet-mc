package xbgd;

import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.Map;

public final class ClientPick {
    private static final Map<Integer, MealNetwork.PickMotion> MOTIONS = new HashMap<>();
    private static boolean pressed;
    private static long nextRefresh;

    static void register() {
        NeoForge.EVENT_BUS.addListener(ClientPick::tick);
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.Clone event) -> {
            MOTIONS.clear();
            pressed = false;
        });
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> {
            MOTIONS.clear();
            pressed = false;
        });
    }

    static void press(AbstractClientPlayer player) {
        if (pressed) return;
        pressed = true;
        nextRefresh = player.level().getGameTime() + PickMining.HOLD_REFRESH;
        if (!active(player)) MealNetwork.send(MealNetwork.Action.PICK_WORK, 1);
    }

    static void sync(MealNetwork.PickMotion motion) {
        MOTIONS.put(motion.player(), motion);
    }

    private static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        long now = mc.level.getGameTime();
        MOTIONS.values().removeIf(m -> now - m.start() >= duration(m));
        if (!pressed) return;
        if (mc.screen != null || !mc.options.keyAttack.isDown() || (!ClientShowcase.holdingPick(mc.player) && !ClientShowcase.directPick(mc.player))) {
            pressed = false;
            MealNetwork.send(MealNetwork.Action.PICK_WORK, 0);
        } else if (now >= nextRefresh) {
            nextRefresh = now + PickMining.HOLD_REFRESH;
            MealNetwork.send(MealNetwork.Action.PICK_WORK, 2);
        }
    }

    private static int duration(MealNetwork.PickMotion motion) {
        return motion.kind().duration;
    }

    static boolean rebounding(AbstractClientPlayer player) {
        var motion = MOTIONS.get(player.getId());
        return motion != null && motion.kind() == PickMining.Kind.REBOUND && active(player);
    }

    public static boolean active(AbstractClientPlayer player) {
        var motion = MOTIONS.get(player.getId());
        return motion != null && player.level().getGameTime() - motion.start() < duration(motion);
    }

    static Long startedAt(AbstractClientPlayer player) {
        var motion = MOTIONS.get(player.getId());
        return motion == null ? null : motion.start();
    }

    static PickAnimation sample(AbstractClientPlayer player, float partial) {
        int side = player.getMainArm() == HumanoidArm.RIGHT ? 1 : -1;
        var motion = MOTIONS.get(player.getId());
        if (motion == null) return new PickAnimation(true, 0, side);
        float age = player.level().getGameTime() - motion.start() + partial;
        return new PickAnimation(motion.kind(), Math.clamp(age / duration(motion), 0, 1), side);
    }

    public static void pose(AbstractClientPlayer player, PlayerModel<?> model, float amount) {
        if (GroundToolRender.renderingViewHand()) {
            var arm = player.getMainArm() == HumanoidArm.RIGHT ? model.rightArm : model.leftArm;
            arm.setRotation(0, 0, 0);
            return;
        }
        var p = sample(player, Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false));
        var rig = p.rig();
        boolean right = p.side() > 0;
        float blend = Math.min(1, amount);
        float blendBack = blend * MealArt.smooth(p.phase() / .06f) * MealArt.smooth((1 - p.phase()) / .1f);
        var arm = right ? model.rightArm : model.leftArm;
        var support = right ? model.leftArm : model.rightArm;
        if (blendBack > 0) {
            pivot(model.body, rig.neck(), blend);
            pivot(model.head, rig.neck(), blend);
            pivot(arm, rig.shoulder(1), blend);
            pivot(support, rig.shoulder(-1), blend);
            rotate(model.body, p, "body", blend);
            rotate(model.head, p, "head", blendBack);
            rotate(right ? model.rightLeg : model.leftLeg, p, "right_leg", blendBack);
            rotate(right ? model.leftLeg : model.rightLeg, p, "left_leg", blendBack);
            model.rightPants.copyFrom(model.rightLeg);
            model.leftPants.copyFrom(model.leftLeg);
        }
        float offset = palmOffset(player);
        aim(arm, rig.arm(1), -offset, blend);
        aim(support, rig.arm(-1), offset, blend);
        model.jacket.copyFrom(model.body);
        model.hat.copyFrom(model.head);
    }

    private static void pivot(ModelPart part, Vector3f pos, float blend) {
        part.setPos(Mth.lerp(blend, part.x, pos.x), Mth.lerp(blend, part.y, pos.y), Mth.lerp(blend, part.z, pos.z));
    }

    private static void rotate(ModelPart part, PickAnimation pose, String bone, float blend) {
        part.setRotation(Mth.lerp(blend, part.xRot, pose.angle(bone, 0)),
                Mth.lerp(blend, part.yRot, pose.angle(bone, 1)), Mth.lerp(blend, part.zRot, pose.angle(bone, 2)));
    }

    static float palmOffset(AbstractClientPlayer player) {
        float offset = player.getSkin().model() == PlayerSkin.Model.SLIM ? .5f : 1;
        return player.getMainArm() == HumanoidArm.RIGHT ? offset : -offset;
    }

    private static void aim(ModelPart arm, Vector3f target, float offset, float blend) {
        var rotation = PickAnimation.armRotation(target, offset);
        arm.setRotation(blendAngle(arm.xRot, rotation.x, blend), blendAngle(arm.yRot, rotation.y, blend),
                blendAngle(arm.zRot, rotation.z, blend));
    }

    private static float blendAngle(float from, float to, float blend) {
        return from + Mth.wrapDegrees((to - from) * Mth.RAD_TO_DEG) * Mth.DEG_TO_RAD * blend;
    }
}
