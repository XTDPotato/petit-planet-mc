package xbgd;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.inventory.InventoryMenu;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ModelEvent;

final class FishShadowRender {
    private record Silhouette(ModelResourceLocation body, ModelResourceLocation tail, double pivot) {
        Silhouette(String kind, String suffix, double pivot) {
            this(model(kind, "body" + suffix), model(kind, "tail" + suffix), pivot);
        }
    }
    private static final Silhouette[] SINGLE = silhouettes("fish_shadow", 4.7);
    private static final Silhouette[] SCHOOL = silhouettes("fish_school_shadow", 2.9);
    private static final RenderType SHADOW = RenderType.entityTranslucent(InventoryMenu.BLOCK_ATLAS);
    private static final ResourceLocation WHITE = ResourceLocation.withDefaultNamespace("textures/misc/white.png");
    private static final RenderType RIM = RenderType.entityCutout(WHITE);
    private static final RenderType GLINT = RenderType.entityTranslucentEmissive(WHITE, false);
    private static final RandomSource RANDOM = RandomSource.create(0L);

    private static Silhouette[] silhouettes(String kind, double pivot) {
        return new Silhouette[]{new Silhouette(kind, "", pivot), new Silhouette(kind, "_v2", pivot)};
    }

    private static ModelResourceLocation model(String kind, String part) {
        return ModelResourceLocation.standalone(Xbgd.id("item/" + kind + "_" + part));
    }

    static void register(IEventBus bus) {
        bus.addListener((ModelEvent.RegisterAdditional event) -> {
            for (var versions : new Silhouette[][]{SINGLE, SCHOOL}) {
                for (var style : versions) {
                    event.register(style.body);
                    event.register(style.tail);
                }
            }
        });
    }

    static void draw(PoseStack pose, MultiBufferSource buffers, boolean school, boolean touching,
                     double time, float opacity, float kick, boolean rare, double age) {
        var style = (school ? SCHOOL : SINGLE)[PlanetSettings.detailedFishShadows() ? 1 : 0];
        pose.pushPose();
        if (!touching) pose.mulPose(Axis.YP.rotationDegrees((float)(Math.sin(time) * (5+9*kick))));
        drawPart(style.body, pose, buffers, opacity, rare, false);
        pose.translate(0, 0, style.pivot / 16);
        pose.mulPose(Axis.YP.rotationDegrees((float)(Math.sin(time-.7) * (17+41*kick))));
        drawPart(style.tail, pose, buffers, opacity, rare, true);
        if (rare) glints(pose, buffers, age, opacity);
        pose.popPose();
    }

    private static void drawPart(ModelResourceLocation part, PoseStack pose, MultiBufferSource buffers,
                                 float opacity, boolean rare, boolean tail) {
        var model = Minecraft.getInstance().getModelManager().getModel(part);
        var quads = model.getQuads(null, null, RANDOM);
        if (rare) {
            // The expanded back faces stay behind the black surface and preserve standard world depth testing.
            pose.pushPose();
            pose.scale(1.12f, 1.15f, tail ? 1.09f : 1.05f);
            var rim = buffers.getBuffer(RIM);
            int stride = DefaultVertexFormat.BLOCK.getVertexSize() / Integer.BYTES;
            for (var quad : quads) {
                int[] data = quad.getVertices();
                for (int i = 3; i >= 0; i--) {
                    int v = i * stride;
                    vertex(rim, pose.last(), Float.intBitsToFloat(data[v]) - .5f,
                            Float.intBitsToFloat(data[v + 1]) - .5f, Float.intBitsToFloat(data[v + 2]) - .5f,
                            177, 249, 88, 255);
                }
            }
            pose.popPose();
        }
        var vertices = buffers.getBuffer(SHADOW);
        pose.pushPose();
        pose.translate(-.5, -.5, -.5);
        for (var quad : quads) {
            vertices.putBulkData(pose.last(), quad, 1, 1, 1, opacity, LightTexture.FULL_BRIGHT,
                    OverlayTexture.NO_OVERLAY, false);
        }
        pose.popPose();
    }

    private static void glints(PoseStack pose, MultiBufferSource buffers, double age, float opacity) {
        for (int i = 0; i < 3; i++) {
            double pulse = ((age + i * 13) % (42 + i * 7)) / 11;
            if (pulse >= 1) continue;
            float shine = (float)Math.sin(pulse * Math.PI);
            float x = (i == 1 ? -.24f : .18f + .055f * i);
            float z = .16f + .07f * i + (float)pulse * .06f;
            float y = .22f + (float)pulse * .045f;
            float size = (.026f + .044f * shine) * (i == 1 ? .75f : 1);
            int alpha = Math.round(255 * shine * opacity);
            var star = buffers.getBuffer(GLINT);
            diamond(star, pose.last(), x, y, z, size, size * .24f, alpha);
            diamond(star, pose.last(), x, y, z, size * .24f, size, alpha);
        }
    }

    private static void diamond(VertexConsumer vertices, PoseStack.Pose pose, float x, float y, float z,
                                float width, float depth, int alpha) {
        vertex(vertices, pose, x - width, y, z, 255, 221, 95, alpha);
        vertex(vertices, pose, x, y, z + depth, 255, 241, 154, alpha);
        vertex(vertices, pose, x + width, y, z, 255, 221, 95, alpha);
        vertex(vertices, pose, x, y, z - depth, 255, 241, 154, alpha);
    }

    private static void vertex(VertexConsumer vertices, PoseStack.Pose pose, float x, float y, float z,
                               int red, int green, int blue, int alpha) {
        vertices.addVertex(pose.pose(), x, y, z).setColor(red, green, blue, alpha).setUv(.5f, .5f)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(pose, 0, 1, 0);
    }
}
