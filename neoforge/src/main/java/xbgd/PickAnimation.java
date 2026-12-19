package xbgd;

import net.minecraft.util.Mth;
import org.joml.Quaternionf;
import org.joml.Vector3f;

record PickAnimation(PickMining.Kind kind, float phase, int side) {
    static final float SCALE = 1.09f, MAIN_GRIP = 7.1f, SUPPORT_GRIP = 2.1f;
    static final float REACH = 9f, VIEW_SCALE = .91f;

    PickAnimation(boolean mining, float phase, int side) {
        this(mining ? PickMining.Kind.MINE : PickMining.Kind.AIR, phase, side);
    }

    boolean mining() { return kind == PickMining.Kind.MINE; }

    float impactPhase() { return (float)PickMining.IMPACT / kind.duration; }

    static float palmY(float offset) {
        return Mth.sqrt(REACH * REACH - offset * offset);
    }

    static Vector3f armRotation(Vector3f target, float offset) {
        // Solve pitch first, then align the palm's horizontal projection.
        var y = palmY(offset);
        var z = -Math.sqrt(Math.max(0, (double)y * y - (double)target.y * target.y));
        return new Vector3f((float)Math.atan2(z, target.y),
                (float)Math.atan2(target.x * z - target.z * offset, target.x * offset + target.z * z), 0);
    }

    String clip() {
        return switch (kind) {
            case MINE -> "animation.planet_pick.mine";
            case CHOP -> "animation.planet_pick.chop";
            case AIR -> "animation.planet_pick.air";
            case REBOUND -> "animation.planet_pick.rebound";
        };
    }

    float angle(String bone, int axis) {
        return CreatureClips.rotation(clip(), bone, phase, axis) * Mth.DEG_TO_RAD * (axis == 0 ? 1 : side);
    }

    Vector3f wrist(float amount) {
        return new Vector3f((.43f + CreatureClips.position(clip(), "first_person", phase, 0) / 16) * side,
                -.33f - .63f * (1 - amount) + CreatureClips.position(clip(), "first_person", phase, 1) / 16,
                -.89f + CreatureClips.position(clip(), "first_person", phase, 2) / 16);
    }

    Quaternionf viewTool() {
        return new Quaternionf().rotationY(-angle("first_person", 1)).rotateX(angle("first_person", 0) - Mth.HALF_PI)
                .rotateY(Mth.HALF_PI + angle("first_person", 2));
    }

    Quaternionf tool() {
        return new Quaternionf().rotationY(angle("pick", 1)).rotateX(-Mth.HALF_PI - angle("pick", 0))
                .rotateY(-Mth.HALF_PI + angle("pick", 2));
    }

    record Rig(Vector3f neck, Vector3f shoulders, Vector3f span, Vector3f reach, Vector3f offset) {
        Vector3f shoulder(int hand) { return new Vector3f(shoulders).fma(-hand, span); }
        Vector3f arm(int hand) { return new Vector3f(reach).fma(hand, offset); }
    }

    Rig rig() {
        var body = new Quaternionf().rotationZYX(angle("body", 2), angle("body", 1), angle("body", 0));
        var neck = body.transform(new Vector3f(0, -12, 0)).add(0, 12, 0);
        var shoulders = body.transform(new Vector3f(0, 2, 0)).add(neck);
        var span = body.transform(new Vector3f(side * 5, 0, 0));
        // Both rigid arms must reach the same handle. Their midpoint lies in the plane
        // perpendicular to the difference between the grip and shoulder spans.
        var offset = tool().transform(new Vector3f(0, (MAIN_GRIP - SUPPORT_GRIP) * SCALE / 2, 0)).add(span);
        var reach = new Vector3f(0, 0, -1).rotateX(angle("grip", 0)).rotateY(angle("grip", 1));
        float sq = offset.lengthSquared();
        reach.fma(-reach.dot(offset) / sq, offset).normalize(Mth.sqrt(REACH * REACH - sq));
        float push = CreatureClips.position(clip(), "grip", phase, 2);
        shoulders.fma(push / reach.length(), reach);
        return new Rig(neck, shoulders, span, reach, offset);
    }
}
