package xbgd;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class ClientKnockdown {
    private static final Map<Integer, Long> starts = new HashMap<>();

    private ClientKnockdown() {}

    static void register() {
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> starts.clear());
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.Clone event) -> starts.clear());
        NeoForge.EVENT_BUS.addListener((EntityLeaveLevelEvent event) -> {
            if (event.getEntity() instanceof AbstractClientPlayer player) starts.remove(player.getId());
        });
    }

    static void sync(ShoreKnockdown.Motion motion) {
        starts.put(motion.playerId(), motion.start());
    }

    public static boolean active(Player player) {
        Long start = starts.get(player.getId());
        if (start == null) return false;
        long elapsed = player.level().getGameTime() - start;
        if (elapsed >= ShoreKnockdown.DURATION || !player.isAlive() || player.isSpectator()) {
            starts.remove(player.getId());
            return false;
        }
        return elapsed >= 0;
    }

    private static float phase(Player player, float partial) {
        return Math.clamp((player.level().getGameTime() - starts.get(player.getId()) + partial)
                / ShoreKnockdown.DURATION, 0, 1);
    }

    public static float eyeDrop(Player player, float partial) {
        return -CreatureClips.position(ShoreKnockdown.CLIP, "hips", phase(player, partial), 1)
                * player.getScale() / 16;
    }

    // PlayerModel instances are shared between players. Restore all changed pivots before reusing one.
    public static Runnable savePose(PlayerModel<?> model) {
        ModelPart[] parts = {model.body, model.head, model.leftArm, model.rightArm, model.leftLeg, model.rightLeg};
        var original = new PartPose[parts.length];
        for (int i = 0; i < parts.length; i++) original[i] = parts[i].storePose();
        return () -> {
            for (int i = 0; i < parts.length; i++) parts[i].loadPose(original[i]);
            copyLayers(model);
        };
    }

    public static void pose(AbstractClientPlayer player, PlayerModel<?> model) {
        float t = phase(player, Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false));
        float blend = MealArt.smooth(t / .09f) * MealArt.smooth((1 - t) / .16f);
        var hips = new Vector3f(0, 12 - CreatureClips.position(ShoreKnockdown.CLIP, "hips", t, 1),
                CreatureClips.position(ShoreKnockdown.CLIP, "hips", t, 2));
        var tilt = new Quaternionf().rotationZYX(angle("body", t, 2), angle("body", t, 1), angle("body", t, 0));
        var neck = tilt.transform(new Vector3f(0, -12, 0)).add(hips);
        apply(model.body, neck, "body", t, blend);
        apply(model.head, neck, "head", t, blend);
        apply(model.leftArm, tilt.transform(new Vector3f(5, -10, 0)).add(hips), "left_arm", t, blend);
        apply(model.rightArm, tilt.transform(new Vector3f(-5, -10, 0)).add(hips), "right_arm", t, blend);
        apply(model.leftLeg, new Vector3f(hips).add(1.9f, 0, 0), "left_leg", t, blend);
        apply(model.rightLeg, new Vector3f(hips).add(-1.9f, 0, 0), "right_leg", t, blend);
        copyLayers(model);
    }

    private static void copyLayers(PlayerModel<?> model) {
        model.jacket.copyFrom(model.body);
        model.hat.copyFrom(model.head);
        model.leftSleeve.copyFrom(model.leftArm);
        model.rightSleeve.copyFrom(model.rightArm);
        model.leftPants.copyFrom(model.leftLeg);
        model.rightPants.copyFrom(model.rightLeg);
    }

    private static float angle(String bone, float t, int axis) {
        return CreatureClips.rotation(ShoreKnockdown.CLIP, bone, t, axis) * Mth.DEG_TO_RAD;
    }

    private static void apply(ModelPart part, Vector3f pivot, String bone, float t, float blend) {
        part.setPos(Mth.lerp(blend, part.x, pivot.x), Mth.lerp(blend, part.y, pivot.y),
                Mth.lerp(blend, part.z, pivot.z));
        part.setRotation(Mth.lerp(blend, part.xRot, angle(bone, t, 0)),
                Mth.lerp(blend, part.yRot, angle(bone, t, 1)), Mth.lerp(blend, part.zRot, angle(bone, t, 2)));
    }
}
