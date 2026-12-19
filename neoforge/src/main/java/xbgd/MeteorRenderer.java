package xbgd;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.neoforged.neoforge.client.NeoForgeRenderTypes;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

final class MeteorRenderer extends EntityRenderer<FlyingMeteor> {
    private static final RenderType BLOOM = NeoForgeRenderTypes.getUnlitTranslucent(
            Xbgd.id("textures/item/flying_star_glow.png"));
    private final RandomSource random = RandomSource.create(0);

    MeteorRenderer(EntityRendererProvider.Context context) { super(context); }

    private static final net.minecraft.world.item.ItemStack DRIFT = Xbgd.DRIFTING_STAR.get().getDefaultInstance();
    private static final RandomSource DRIFT_RANDOM = RandomSource.create(0);

    static void drifting(net.minecraft.world.level.Level level, net.minecraft.core.BlockPos pos, float partial,
                         PoseStack pose, MultiBufferSource buffers) {
        var mc = Minecraft.getInstance();
        // One clockwise turn in twelve seconds, continuous through the beach pickup animation.
        float phase = (Math.floorMod(level.getGameTime() + pos.hashCode(), 240) + partial) / 240f;
        pose.pushPose();
        pose.translate(0, .50 + .032 * Math.sin(phase * Math.TAU * 3), 0);
        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(-360 * phase));
        var model = mc.getItemRenderer().getModel(DRIFT,level,null,0);
        var surface = buffers.getBuffer(NeoForgeRenderTypes.getUnlitTranslucent(
                net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS));
        pose.translate(-.5,-.5,-.5);
        for (var quad : model.getQuads(null,null,DRIFT_RANDOM)) {
            surface.putBulkData(pose.last(),quad,1,1,1,1,LightTexture.FULL_BRIGHT,OverlayTexture.NO_OVERLAY,false);
        }
        pose.popPose();

        pose.mulPose(mc.getEntityRenderDispatcher().cameraOrientation());
        pose.translate(0, 0, -.12);
        var glow = buffers.getBuffer(BLOOM);
        float r = .59f;
        glowCorner(glow, pose.last(), -r,-r,0,0);
        glowCorner(glow, pose.last(), r,-r,1,0);
        glowCorner(glow, pose.last(), r,r,1,1);
        glowCorner(glow, pose.last(), -r,r,0,1);
        pose.popPose();
    }

    @Override public ResourceLocation getTextureLocation(FlyingMeteor star) {
        return net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS;
    }

    @Override public void render(FlyingMeteor star, float yaw, float partial, PoseStack pose,
                                 MultiBufferSource buffers, int light) {
        float age = star.tickCount + partial;
        pose.pushPose();
        pose.translate(0, star.getBbHeight() * .5, 0);
        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(age * 2));
        pose.mulPose(Axis.ZP.rotationDegrees(age * 3));
        pose.scale(.65f, .65f, .65f);
        var model = Minecraft.getInstance().getItemRenderer().getModel(star.getItem(), star.level(), null, 0);
        var surface = buffers.getBuffer(NeoForgeRenderTypes.getUnlitTranslucent(getTextureLocation(star)));
        pose.translate(-.5, -.5, -.5);
        for (var quad : model.getQuads(null, null, random)) {
            float tint = quad.getDirection().getAxis() == net.minecraft.core.Direction.Axis.Z ? 1 : .86f;
            surface.putBulkData(pose.last(), quad, 1, tint, tint, 1, LightTexture.FULL_BRIGHT,
                    OverlayTexture.NO_OVERLAY, false);
        }
        pose.popPose();

        var camera = entityRenderDispatcher.camera;
        var center = star.getPosition(partial);
        var view = camera.getPosition().subtract(center.add(0, star.getBbHeight() * .5, 0)).normalize();
        // The bloom alone faces the camera. The edges and amber rim stay in world space.
        pose.pushPose();
        pose.translate(view.x * .22, view.y * .22, view.z * .22);
        pose.mulPose(entityRenderDispatcher.cameraOrientation());
        double yawAngle = Math.toRadians(age * 2);
        float facing = (float)Math.abs(view.x * Math.sin(yawAngle) + view.z * Math.cos(yawAngle));
        float glowRadius = .285f * (.62f + .38f * facing);
        var glow = buffers.getBuffer(BLOOM);
        glowCorner(glow, pose.last(), -glowRadius, -glowRadius, 0, 0);
        glowCorner(glow, pose.last(), glowRadius, -glowRadius, 1, 0);
        glowCorner(glow, pose.last(), glowRadius, glowRadius, 1, 1);
        glowCorner(glow, pose.last(), -glowRadius, glowRadius, 0, 1);
        pose.popPose();
        var out = buffers.getBuffer(RenderType.textBackground());
        var matrix = pose.last().pose();
        for (int i = 0; i < 26 && star.samples() > 2; i++) {
            double t = (age * .083 + i * .618) % 1;
            double sample = t * (star.samples() - 2);
            int k = (int) sample;
            var a = star.previous(k);
            var b = star.previous(k + 1);
            var p = a.lerp(b, sample - k).subtract(center);
            double f = i * 2.4, radius = (.04 + .035 * (i % 4)) * (1 + t * .55);
            p = p.add(Math.cos(f) * radius, Math.sin(f) * radius, Math.sin(f * 2) * radius);
            Vec3 step = star.previous(k + 2).subtract(a);
            if (step.lengthSqr() < .00001) continue;
            var tail = p.add(step.normalize().scale((.12 + .065 * (i % 5)) * (1 - t * .76)));
            streak(out, matrix, view, p, tail, .019 * (1 - .65 * t),
                    t < .3 ? 0xffffefae : t < .64 ? 0xefffa765 : 0xbcffabc6);
        }
        // Sparks radiate in different planes, independently of the solid star's rotation.
        for (int i = 0; i < 18; i++) {
            double t = (age * .087 + i * .43) % 1, a = i * 2.4 + age * .012;
            var dir = new Vec3(Math.cos(a), Math.sin(a), Math.sin(i * 4.7)).normalize();
            streak(out, matrix, view, dir.scale(.11 + .29 * t), dir.scale(.18 + .32 * t),
                    .018 * Math.sin(Math.PI * t), t < .68 ? 0xfffff8ce : 0xffffb078);
        }
        pose.popPose();
        super.render(star, yaw, partial, pose, buffers, light);
    }

    private static void glowCorner(VertexConsumer out, PoseStack.Pose pose, float x, float y, float u, float v) {
        out.addVertex(pose.pose(),x,y,0).setColor(0xffffffff).setUv(u,v)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(pose,0,0,1);
    }

    private static void streak(VertexConsumer out, Matrix4f matrix, Vec3 view, Vec3 p, Vec3 q,
                               double width, int color) {
        var normal = q.subtract(p).cross(view).normalize().scale(width);
        var tip = normal.scale(.24);
        vertex(out, matrix, p.subtract(normal), color);
        vertex(out, matrix, p.add(normal), color);
        vertex(out, matrix, q.add(tip), color);
        vertex(out, matrix, q.subtract(tip), color);
    }

    private static void vertex(VertexConsumer out, Matrix4f matrix, Vec3 p, int color) {
        out.addVertex(matrix, (float)p.x, (float)p.y, (float)p.z).setColor(color).setLight(LightTexture.FULL_BRIGHT);
    }
}
