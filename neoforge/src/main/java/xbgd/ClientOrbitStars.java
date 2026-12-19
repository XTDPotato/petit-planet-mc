package xbgd;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.NeoForge;

import java.util.ArrayList;
import java.util.List;

final class ClientOrbitStars {
    private static final int MAX_EFFECTS = 128;
    private static final int RING_STEPS = 48;
    private static final float RADIUS = .55f, DEPTH = .20f;
    private static final List<Effect> EFFECTS = new ArrayList<>();

    private record Effect(OrbitStars.Cue cue, ClientLevel level, long start) {}

    static void register() {
        NeoForge.EVENT_BUS.addListener(ClientOrbitStars::render);
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> EFFECTS.clear());
        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post event) -> {
            var level = Minecraft.getInstance().level;
            EFFECTS.removeIf(effect -> level != effect.level || level.getGameTime() - effect.start >= effect.cue.ticks());
        });
    }

    static void show(OrbitStars.Cue cue) {
        var level = Minecraft.getInstance().level;
        if (level == null || !level.dimension().location().equals(cue.dimension())) return;
        EFFECTS.removeIf(effect -> effect.level == level && effect.cue.entityId() == cue.entityId()
                && (cue.entityId() != OrbitStars.FIXED || effect.cue.pos().equals(cue.pos())));
        if (EFFECTS.size() >= MAX_EFFECTS) EFFECTS.removeFirst();
        EFFECTS.add(new Effect(cue, level, level.getGameTime()));
    }

    private static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS || EFFECTS.isEmpty()) return;
        var mc = Minecraft.getInstance();
        var level = mc.level;
        var camera = event.getCamera();
        var pose = event.getPoseStack();
        var buffers = mc.renderBuffers().bufferSource();
        var type = RenderType.debugQuads();
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        boolean drew = false;
        for (var effect : EFFECTS) {
            if (effect.level != level) continue;
            float age = level.getGameTime() - effect.start + partial;
            if (age < 0 || age >= effect.cue.ticks()) continue;
            Vec3 point = effect.cue.pos();
            if (effect.cue.entityId() != OrbitStars.FIXED) {
                var target = level.getEntity(effect.cue.entityId());
                if (target == null || !target.isAlive()) continue;
                point = target.getPosition(partial).add(0, target.getBbHeight() + .35, 0);
            }
            var offset = point.subtract(camera.getPosition());
            if (offset.lengthSqr() > 64 * 64) continue;
            float fade = MealArt.smooth(age / 3) * MealArt.smooth((effect.cue.ticks() - age) / 5);
            pose.pushPose();
            pose.translate(offset.x, offset.y, offset.z);
            pose.mulPose(mc.getEntityRenderDispatcher().cameraOrientation());
            draw(pose, buffers.getBuffer(type), age, fade);
            pose.popPose();
            drew = true;
        }
        if (drew) buffers.endBatch(type);
    }

    private static void draw(PoseStack pose, VertexConsumer ink, float age, float fade) {
        pose.pushPose();
        pose.mulPose(Axis.ZP.rotationDegrees(33));
        ring(pose.last(), ink, .042f, color(0xffa319, fade * .24f));
        ring(pose.last(), ink, .015f, color(0xffe59a, fade));
        for (int i = 0; i < 3; i++) {
            float angle = age * Mth.TWO_PI / 31 + i * Mth.TWO_PI / 3;
            pose.pushPose();
            pose.translate(RADIUS * Mth.cos(angle), DEPTH * Mth.sin(angle), .006);
            pose.mulPose(Axis.ZP.rotationDegrees(-33 + 12 * Mth.sin(angle)));
            float size = .128f + .014f * Mth.sin(angle);
            star(pose.last(), ink, size * 1.4f, color(0xffa118, fade * .22f), .001f);
            star(pose.last(), ink, size, color(0xffa818, fade), .002f);
            star(pose.last(), ink, size * .76f, color(0xffe077, fade), .003f);
            pose.popPose();
        }
        pose.popPose();
    }

    private static void ring(PoseStack.Pose pose, VertexConsumer ink, float width, int color) {
        for (int i = 0; i < RING_STEPS; i++) {
            float a = i * Mth.TWO_PI / RING_STEPS, b = (i + 1) * Mth.TWO_PI / RING_STEPS;
            vertex(pose, ink, a, RADIUS + width, DEPTH + width, 0, color);
            vertex(pose, ink, b, RADIUS + width, DEPTH + width, 0, color);
            vertex(pose, ink, b, RADIUS - width, DEPTH - width, 0, color);
            vertex(pose, ink, a, RADIUS - width, DEPTH - width, 0, color);
        }
    }

    private static void star(PoseStack.Pose pose, VertexConsumer ink, float size, int color, float z) {
        for (int i = 0; i < 10; i += 2) {
            float a = Mth.HALF_PI + i * Mth.PI / 5;
            ink.addVertex(pose, 0, 0, z).setColor(color);
            vertex(pose, ink, a, size, size, z, color);
            vertex(pose, ink, a + Mth.PI / 5, size * .58f, size * .58f, z, color);
            vertex(pose, ink, a + Mth.PI * 2 / 5, size, size, z, color);
        }
    }

    private static void vertex(PoseStack.Pose pose, VertexConsumer ink, float angle, float x, float y, float z, int color) {
        ink.addVertex(pose, Mth.cos(angle) * x, Mth.sin(angle) * y, z).setColor(color);
    }

    private static int color(int rgb, float alpha) {
        return Math.round(255 * alpha) << 24 | rgb;
    }
}
