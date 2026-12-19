package xbgd;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.util.Mth;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.client.event.RenderPlayerEvent;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import org.lwjgl.glfw.GLFW;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.Map;

public final class ClientExhaustion {
    private static final String CLIP = "animation.player.exhaustion";
    private static final Map<Integer, Long> starts = new HashMap<>();

    private ClientExhaustion() {}

    static void register() {
        ClientKnockdown.register();
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, ClientExhaustion::mouse);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, (InputEvent.MouseScrollingEvent event) -> {
            var mc = Minecraft.getInstance();
            if (mc.screen == null && mc.player != null && ClientPick.rebounding(mc.player)) event.setCanceled(true);
        });
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, ClientExhaustion::movement);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, (InputEvent.InteractionKeyMappingTriggered event) -> {
            if (!locked()) return;
            event.setSwingHand(false);
            event.setCanceled(true);
        });
        NeoForge.EVENT_BUS.addListener(ClientExhaustion::renderWaves);
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> starts.clear());
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.Clone event) -> starts.clear());
    }

    static void sync(MealNetwork.ExhaustionMotion motion) {
        starts.put(motion.playerId(), motion.start());
        var player = Minecraft.getInstance().player;
        if (player != null && player.getId() == motion.playerId()) ClientMeals.exhausted();
    }

    public static boolean active(AbstractClientPlayer player, float partialTick) {
        Long start = starts.get(player.getId());
        if (start == null) return false;
        double now = player.level().getGameTime() + partialTick;
        if (now - start >= Exhaustion.DURATION_TICKS) {
            starts.remove(player.getId());
            return false;
        }
        return now >= start;
    }

    public static boolean movementLocked(AbstractClientPlayer player) {
        return player != null && player.isAlive() && !player.isSpectator()
                && (active(player, 0) || ClientKnockdown.active(player) || ClientPick.rebounding(player));
    }

    public static boolean blocksKey(InputConstants.Key key) {
        return key.getValue() != GLFW.GLFW_KEY_ESCAPE
                && movementLocked(Minecraft.getInstance().player);
    }

    public static void posePlayer(AbstractClientPlayer player, PlayerModel<?> model) {
        float partial = Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false);
        float elapsed = progress(player, partial);
        float blend = poseBlend(elapsed);
        boolean leftHanded = player.getMainArm() == HumanoidArm.LEFT && !ClientTongs.showsTongs(player);
        var freeArm = leftHanded ? model.rightArm : model.leftArm;
        var freeSleeve = leftHanded ? model.rightSleeve : model.leftSleeve;
        float basePitch = model.crouching ? .5f : 0;
        model.body.xRot = Mth.lerp(blend, model.body.xRot, basePitch + rotation("body", elapsed, 0));
        model.body.yRot = blendAngle(blend, model.body.yRot, 0);
        model.body.zRot = Mth.lerp(blend, model.body.zRot, rotation("body", elapsed, 2));
        var body = new Quaternionf().rotationZYX(model.body.zRot, model.body.yRot, model.body.xRot);
        model.head.xRot = blendAngle(blend, model.head.xRot, model.body.xRot + rotation("head", elapsed, 0));
        model.head.yRot = blendAngle(blend, model.head.yRot, model.body.yRot);
        model.head.zRot = blendAngle(blend, model.head.zRot, model.body.zRot + rotation("head", elapsed, 2));
        poseFreeArm(freeArm, elapsed, leftHanded, body);
        freeSleeve.copyFrom(freeArm);
        model.jacket.copyFrom(model.body);
        model.hat.copyFrom(model.head);
    }

    private static float rotation(String bone, float elapsed, int axis) {
        return CreatureClips.rotation(CLIP, bone, elapsed, axis) * Mth.DEG_TO_RAD;
    }

    static void poseFreeArm(AbstractClientPlayer player, ModelPart arm, float partial) {
        poseFreeArm(arm, progress(player, partial), false, new Quaternionf());
    }

    private static void poseFreeArm(ModelPart arm, float elapsed, boolean mirrored, Quaternionf torso) {
        float blend = poseBlend(elapsed);
        float side = mirrored ? -1 : 1;
        var target = new Quaternionf(torso).rotateZYX(side * rotation("free_arm", elapsed, 2),
                side * rotation("free_arm", elapsed, 1), rotation("free_arm", elapsed, 0))
                .getEulerAnglesZYX(new Vector3f());
        arm.xRot = blendAngle(blend, arm.xRot, target.x);
        arm.yRot = blendAngle(blend, arm.yRot, target.y);
        arm.zRot = blendAngle(blend, arm.zRot, target.z);
    }

    private static float blendAngle(float blend, float from, float to) {
        return from + blend * Mth.wrapDegrees((to - from) * Mth.RAD_TO_DEG) * Mth.DEG_TO_RAD;
    }

    private static float poseBlend(float elapsed) {
        return MealArt.smooth(elapsed / .24f) * MealArt.smooth((1 - elapsed) / .24f);
    }

    private static float progress(AbstractClientPlayer player, float partial) {
        Long start = starts.get(player.getId());
        if (start == null) return 0;
        return Mth.clamp((float) (player.level().getGameTime() + partial - start) / Exhaustion.DURATION_TICKS, 0, 1);
    }

    private static void renderWaves(RenderPlayerEvent.Post event) {
        if (!(event.getEntity() instanceof AbstractClientPlayer player)) return;
        float partial = event.getPartialTick();
        if (!active(player, partial) || ClientKnockdown.active(player)) return;
        float elapsed = progress(player, partial);
        float reveal = MealArt.smooth((elapsed - .13f) / .12f);
        float fade = MealArt.smooth((.94f - elapsed) / .16f);
        if (reveal <= 0 || fade <= 0) return;

        PoseStack pose = event.getPoseStack();
        MultiBufferSource buffers = event.getMultiBufferSource();
        var ink = buffers.getBuffer(RenderType.debugQuads());
        pose.pushPose();
        pose.translate(0, player.getBbHeight() * .58, 0);
        pose.mulPose(Minecraft.getInstance().getEntityRenderDispatcher().cameraOrientation());
        for (int side = -1; side <= 1; side += 2) {
            for (int row = 0; row < 3; row++) {
                wave(ink, pose, side, row, elapsed, reveal, fade);
            }
        }
        pose.popPose();
    }

    private static void wave(VertexConsumer ink, PoseStack pose, int side, int row, float elapsed, float reveal, float fade) {
        float base = .39f - Math.abs(row - 1) * .045f;
        float extent = (.43f - Math.abs(row - 1) * .065f) * reveal;
        float height = .14f * (1 - row);
        float phase = -elapsed * 16 + row * 1.2f + side * .75f;
        for (int pass = 0; pass < 2; pass++) {
            var matrix = pose.last();
            int color = pass == 0 ? 0xff941a : 0xffc536;
            int alpha = Math.round((pass == 0 ? 145 : 255) * reveal * fade);
            float width = pass == 0 ? .032f : .018f;
            float depth = pass * -.002f;
            float lastX = side * base;
            float lastY = height + wiggle(0, phase, row);
            for (int step = 1; step <= 20; step++) {
                float along = step / 20f;
                float x = side * (base + along * extent);
                float y = height * (1 + along * .72f) + wiggle(along, phase, row);
                float inner = width * taper((step - 1) / 20f);
                float outer = width * taper(along);
                int argb = alpha << 24 | color;
                ink.addVertex(matrix, lastX, lastY + inner, depth).setColor(argb);
                ink.addVertex(matrix, lastX, lastY - inner, depth).setColor(argb);
                ink.addVertex(matrix, x, y - outer, depth).setColor(argb);
                ink.addVertex(matrix, x, y + outer, depth).setColor(argb);
                lastX = x;
                lastY = y;
            }
        }
    }

    private static float wiggle(float along, float phase, int row) {
        return .035f * Mth.sin(along * Mth.TWO_PI * (2.1f + row * .17f) + phase);
    }

    private static float taper(float along) {
        return .25f + .75f * MealArt.smooth(Math.min(along, 1 - along) * 6);
    }

    private static void mouse(InputEvent.MouseButton.Pre event) {
        var mc = Minecraft.getInstance();
        if (mc.screen != null || event.getAction() != GLFW.GLFW_PRESS) return;
        if (locked() || (mc.options.keyAttack.matchesMouse(event.getButton()) && toolPress())) event.setCanceled(true);
    }

    public static boolean interceptKey(int key, int scan, int action) {
        var mc = Minecraft.getInstance();
        return mc.screen == null && action == GLFW.GLFW_PRESS && mc.options.keyAttack.matches(key, scan)
                && (locked() || toolPress());
    }

    private static boolean toolPress() {
        var player = Minecraft.getInstance().player;
        if (player == null || !player.isAlive() || player.isSpectator() || ClientFishing.active()
                || ClientParcels.active(player) || ClientCatchInspection.active() || ClientPrecisionPlanting.pointerOpen()) return false;
        if (ClientPrecisionPlanting.active() && ClientPrecisionPlanting.selected() != null) return false;
        int strength = MealNetwork.clientState.strength();
        boolean exhausted = ClientShowcase.holdingRod(player) ? strength <= 1 : strength == 0
                && (ClientNet.holding(player) || ClientTongs.equipped(player) || ClientShowcase.holdingPick(player)
                || !player.isCreative() && ClientPrecisionPlanting.equipped(player));
        if (!exhausted) return false;
        MealNetwork.send(MealNetwork.Action.EXHAUSTED_PRESS, 0);
        return true;
    }

    private static void movement(MovementInputUpdateEvent event) {
        if (!(event.getEntity() instanceof AbstractClientPlayer player) || !movementLocked(player)) return;
        var input = event.getInput();
        input.forwardImpulse = input.leftImpulse = 0;
        input.up = input.down = input.left = input.right = input.jumping = input.shiftKeyDown = false;
        player.setSprinting(false);
        if (ClientKnockdown.active(player)) player.setDeltaMovement(0, Math.min(0, player.getDeltaMovement().y), 0);
    }

    private static boolean locked() {
        var player = Minecraft.getInstance().player;
        return movementLocked(player);
    }
}
