package xbgd;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;

final class FishingAimRender {
    enum Target { FISH, WATER, BLOCK }

    private static final int WATER_INK = 0xffc7fbff;
    private static final int BLOCK_INK = 0xffff4056;
    private static final double STEP = 2 * Math.PI / 96;
    private static final double RING = Fishing.RADIUS - .013;
    private static final double[][] FLOAT = {
            {0, -.141}, {.020, -.137}, {.032, -.117}, {.039, -.075},
            {.066, -.046}, {.085, -.015}, {.090, .026}, {.079, .062},
            {.051, .092}, {0, .107}, {-.051, .092}, {-.079, .062},
            {-.090, .026}, {-.085, -.015}, {-.066, -.046}, {-.039, -.075},
            {-.032, -.117}, {-.020, -.137}, {0, -.141}
    };
    private static final double[][] FLOAT_SEAM = {{-.087,.014}, {-.048,.033}, {0,.039}, {.048,.033}, {.087,.014}};

    private FishingAimRender() {}

    static void trace(VertexConsumer out, PoseStack pose, Vec3 center, float opacity) {
        pose.pushPose();
        pose.translate(center.x, center.y, center.z);
        band(out, pose.last(), RING, .012, ToolWheel.color(0x71a1efff, opacity), false, false);
        pose.popPose();
    }

    static void target(VertexConsumer out, PoseStack pose, Vec3 center, Direction normal,
                       float yaw, float pitch, Target target) {
        boolean blocked = target == Target.BLOCK;
        int ink = blocked ? BLOCK_INK : WATER_INK;
        pose.pushPose();
        pose.translate(center.x, center.y, center.z);
        pose.mulPose(normal.getRotation());
        var plane = pose.last();
        // A feathered skirt reads as a glow even when the active shader has no bloom.
        band(out, plane, RING, .080, ToolWheel.color(ink, .28f), false, true);
        if (!blocked) band(out, plane, RING + .054, .012, 0x4587e6ff, false, false);
        band(out, plane, RING, target == Target.FISH ? .031 : .038, ink, target != Target.FISH, false);

        if (normal == Direction.UP) pose.mulPose(Axis.YP.rotationDegrees(-yaw));
        if (blocked) {
            stroke(out, pose.last(), -.098, -.098, .098, .098, .044, ink);
            stroke(out, pose.last(), -.098, .098, .098, -.098, .044, ink);
        } else {
            // Keep the symbol upright in the view while the ring stays on the water.
            pose.translate(0, .077, 0);
            pose.mulPose(Axis.YP.rotationDegrees(180));
            pose.mulPose(Axis.XP.rotationDegrees(90-pitch));
            fillFloat(out, pose.last());
            path(out, pose.last(), FLOAT, .021, ink);
            path(out, pose.last(), FLOAT_SEAM, .016, ink);
        }
        pose.popPose();
    }

    private static void fillFloat(VertexConsumer out, PoseStack.Pose pose) {
        int color = 0x4987e6ff;
        for (int i = 1; i < FLOAT.length; i++) {
            double[] a = FLOAT[i-1], b = FLOAT[i];
            vertex(out, pose, 0, 0, color);
            vertex(out, pose, a[0], a[1], color);
            vertex(out, pose, b[0], b[1], color);
            vertex(out, pose, 0, 0, color);
        }
    }

    private static void band(VertexConsumer out, PoseStack.Pose pose, double radius, double width, int color,
                             boolean dashed, boolean feather) {
        double half = width / 2;
        for (int i = 0; i < 96; i++) {
            if (dashed && i % 4 >= 2) continue;
            double a = i * STEP, b = (i + 1) * STEP;
            if (feather) {
                strip(out, pose, radius-half, radius, a, b, color & 0x00ffffff, color);
                strip(out, pose, radius, radius+half, a, b, color, color & 0x00ffffff);
            } else {
                strip(out, pose, radius-half, radius+half, a, b, color, color);
            }
        }
    }

    private static void strip(VertexConsumer out, PoseStack.Pose pose, double inner, double outer,
                              double a, double b, int inside, int outside) {
        double ax = Math.cos(a), az = Math.sin(a), bx = Math.cos(b), bz = Math.sin(b);
        vertex(out, pose, ax*inner, az*inner, inside);
        vertex(out, pose, bx*inner, bz*inner, inside);
        vertex(out, pose, bx*outer, bz*outer, outside);
        vertex(out, pose, ax*outer, az*outer, outside);
    }

    private static void path(VertexConsumer out, PoseStack.Pose pose, double[][] points, double width, int color) {
        for (int i = 1; i < points.length; i++) {
            double[] a = points[i-1], b = points[i];
            stroke(out, pose, a[0], a[1], b[0], b[1], width, color);
        }
    }

    private static void stroke(VertexConsumer out, PoseStack.Pose pose, double x1, double z1,
                               double x2, double z2, double width, int color) {
        double dx = x2-x1, dz = z2-z1;
        double scale = width / (2 * Math.hypot(dx, dz));
        double x = dx*scale, z = dz*scale;
        vertex(out, pose, x1-x-z, z1-z+x, color);
        vertex(out, pose, x1-x+z, z1-z-x, color);
        vertex(out, pose, x2+x+z, z2+z-x, color);
        vertex(out, pose, x2+x-z, z2+z+x, color);
    }

    private static void vertex(VertexConsumer out, PoseStack.Pose pose, double x, double z, int color) {
        FishingRodRender.effectVertex(out, pose, new Vec3(x, 0, z), color, .5f, .5f);
    }
}
