package xbgd;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.util.Mth;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderPlayerEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.lwjgl.glfw.GLFW;

import java.util.HashMap;
import java.util.Map;

public final class ClientExhaustion {
    private static final Map<Integer, Long> starts = new HashMap<>();

    private ClientExhaustion() {}

    static void register() {
        NeoForge.EVENT_BUS.addListener(ClientExhaustion::mouse);
        NeoForge.EVENT_BUS.addListener(ClientExhaustion::renderWaves);
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> starts.clear());
    }

    static void sync(MealNetwork.ExhaustionMotion motion) {
        starts.put(motion.playerId(), motion.start());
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
        return player != null && active(player, 0);
    }

    public static boolean blocksKey(InputConstants.Key key) {
        return key.getValue() != GLFW.GLFW_KEY_ESCAPE
                && movementLocked(Minecraft.getInstance().player);
    }

    public static void posePlayer(AbstractClientPlayer player, PlayerModel<?> model) {
        float blend = progress(player, Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false));
        float eased = poseEnvelope(blend);
        model.head.xRot += 0.14f * eased;
        model.body.xRot += 0.04f * eased;
        var arm = model.leftArm;
        arm.xRot = Mth.lerp(eased, arm.xRot, -1.12f);
        arm.yRot = Mth.lerp(eased, arm.yRot, -0.18f);
        arm.zRot = Mth.lerp(eased, arm.zRot, 0.46f);
        model.leftSleeve.copyFrom(arm);
        model.jacket.copyFrom(model.body);
        model.hat.copyFrom(model.head);
    }

    private static float poseEnvelope(float progress) {
        return Math.min(MealArt.smooth(progress / 0.18f), MealArt.smooth((1 - progress) / 0.22f));
    }

    public static float poseBlend(AbstractClientPlayer player, float partialTick) {
        return poseEnvelope(progress(player, partialTick));
    }

    private static float progress(AbstractClientPlayer player, float partial) {
        Long start = starts.get(player.getId());
        if (start == null) return 0;
        return Mth.clamp((float) (player.level().getGameTime() + partial - start) / Exhaustion.DURATION_TICKS, 0, 1);
    }

    private static void renderWaves(RenderPlayerEvent.Post event) {
        if (!(event.getEntity() instanceof AbstractClientPlayer player)) return;
        float partial = event.getPartialTick();
        if (!active(player, partial)) return;
        float elapsed = progress(player, partial);
        int alpha = Math.round(220 * poseEnvelope(elapsed));
        if (alpha <= 0) return;

        PoseStack pose = event.getPoseStack();
        MultiBufferSource buffers = event.getMultiBufferSource();
        var lines = buffers.getBuffer(RenderType.lines());
        pose.pushPose();
        double t = elapsed * 25;
        for (int side : new int[]{-1, 1}) {
            for (int row = 0; row < 3; row++) {
                float centerY = 0.62f + row * 0.32f;
                float length = 0.53f - row * 0.035f;
                float phase = (float) (t + row * 1.8 + side * 0.7);
                float previousX = side * (0.42f + row * 0.025f);
                float previousY = centerY - length * 0.5f;
                for (int step = 1; step <= 16; step++) {
                    float along = step / 16f;
                    float y = centerY - length * 0.5f + along * length;
                    float x = side * (0.42f + row * 0.025f)
                            + (float) Math.sin(along * Math.PI * 4 + phase) * 0.075f;
                    line(lines, pose, previousX, previousY, x, y, 0xF2, 0x77, 0x16, alpha);
                    previousX = x;
                    previousY = y;
                }
            }
        }
        pose.popPose();
    }

    private static void line(VertexConsumer vertices, PoseStack pose,
                             float x1, float y1, float x2, float y2, int red, int green, int blue, int alpha) {
        var matrix = pose.last();
        vertices.addVertex(matrix, x1, y1, -0.13f).setColor(red, green, blue, alpha).setNormal(matrix, 0, 0, 1);
        vertices.addVertex(matrix, x2, y2, -0.13f).setColor(red, green, blue, alpha).setNormal(matrix, 0, 0, 1);
    }

    private static void mouse(InputEvent.MouseButton.Pre event) {
        if (locked()) event.setCanceled(true);
    }

    private static boolean locked() {
        var player = Minecraft.getInstance().player;
        return player != null && player.isAlive() && !player.isSpectator() && active(player, 0);
    }
}
