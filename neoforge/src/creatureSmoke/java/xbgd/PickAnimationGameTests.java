package xbgd;

import com.google.gson.Gson;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Intersectionf;
import org.joml.Quaternionf;
import org.joml.Vector3f;

@GameTestHolder(Xbgd.ID)
@PrefixGameTestTemplate(false)
public final class PickAnimationGameTests {
    record Model(Cube[] elements) {}
    private record Rotation(float[] origin, float angle) {}
    record Cube(float[] from, float[] to, Rotation rotation) {
        Box at(Vector3f grip, Quaternionf tool, float scale) {
            var half = new Vector3f(to).sub(new Vector3f(from)).mul(.5f);
            var center = new Vector3f(from).add(half);
            var orientation = new Quaternionf(tool);
            if (rotation != null) {
                var origin = new Vector3f(rotation.origin);
                center.sub(origin).rotateZ(rotation.angle * Mth.DEG_TO_RAD).add(origin);
                orientation.rotateZ(rotation.angle * Mth.DEG_TO_RAD);
            }
            center.sub(8, PickAnimation.MAIN_GRIP, 8).mul(scale).rotate(tool).add(grip);
            return new Box(center, orientation, half.mul(scale));
        }
    }

    record Box(Vector3f center, Quaternionf q, Vector3f half) {
        Vector3f x() { return q.transform(new Vector3f(1, 0, 0)); }
        Vector3f y() { return q.transform(new Vector3f(0, 1, 0)); }
        Vector3f z() { return q.transform(new Vector3f(0, 0, 1)); }
        boolean touches(Box b) {
            return Intersectionf.testObOb(center, x(), y(), z(), half, b.center, b.x(), b.y(), b.z(), b.half);
        }
        float nearestCameraZ() {
            return center.z + Math.abs(x().z) * half.x + Math.abs(y().z) * half.y + Math.abs(z().z) * half.z;
        }
    }

    static Model model() {
        var resource = PickAnimationGameTests.class.getResourceAsStream("/assets/xbgd/models/item/planet_pick_held.json");
        try (var reader = new InputStreamReader(Objects.requireNonNull(resource), StandardCharsets.UTF_8)) {
            return new Gson().fromJson(reader, Model.class);
        } catch (java.io.IOException ex) {
            throw new IllegalStateException(ex);
        }
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void pickClearsHeadAndCamera(GameTestHelper helper) {
        var pick = model();
        for (int side : new int[]{-1, 1}) {
            for (var kind : PickMining.Kind.values()) {
                for (int i = 0; i <= 120; i++) {
                    var frame = new PickAnimation(kind, i / 120f, side);
                    var rig = frame.rig();
                    var main = rig.shoulder(1).add(rig.arm(1));
                    var support = rig.shoulder(-1).add(rig.arm(-1));
                    var shaft = new Vector3f(0, PickAnimation.SUPPORT_GRIP - PickAnimation.MAIN_GRIP, 0);
                    helper.assertTrue(shaft.mul(PickAnimation.SCALE).rotate(frame.tool()).add(main).distance(support) < .001f
                            && Math.abs(rig.arm(1).length() - PickAnimation.REACH) < .001f
                            && Math.abs(rig.arm(-1).length() - PickAnimation.REACH) < .001f, "挥动时握点脱离斧镐");
                    for (float width : new float[]{.5f, 1}) {
                        for (int hand : new int[]{1, -1}) {
                            float offset = -side * hand * width;
                            var rotation = PickAnimation.armRotation(rig.arm(hand), offset);
                            var palm = new Vector3f(offset, PickAnimation.palmY(offset), 0)
                                    .rotate(new Quaternionf().rotationZYX(rotation.z, rotation.y, rotation.x));
                            helper.assertTrue(palm.distance(rig.arm(hand)) < .002f, "手掌未贴合握点 " + frame);
                        }
                    }
                    var q = new Quaternionf().rotationZYX(frame.angle("head", 2), frame.angle("head", 1), frame.angle("head", 0));
                    var head = new Box(new Vector3f(0, -4, 0).rotate(q).add(rig.neck()), q, new Vector3f(4.5f));
                    var t = new Quaternionf().rotationZYX(frame.angle("body", 2), frame.angle("body", 1), frame.angle("body", 0));
                    var torso = new Box(new Vector3f(0, 6, 0).rotate(t).add(rig.neck()), t, new Vector3f(4.25f, 6.25f, 2.25f));
                    for (var cube : pick.elements) {
                        var tool = cube.at(main, frame.tool(), PickAnimation.SCALE);
                        helper.assertTrue(!tool.touches(head) && !tool.touches(torso), "斧镐穿过玩家 " + frame);
                        helper.assertTrue(cube.at(frame.wrist(1), frame.viewTool(), PickAnimation.VIEW_SCALE / 16)
                                .nearestCameraZ() < -.1f, "第一人称斧镐过近 " + frame);
                    }
                }
            }
        }
        helper.succeed();
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void mineStrikesDownAndMissSweepsAcross(GameTestHelper helper) {
        for (int side : new int[]{-1, 1}) {
            var hit = new PickAnimation(true, (float)PickMining.IMPACT / PickMining.DURATION, side);
            var rig = hit.rig();
            var tip = new Vector3f(6.6f, 12 - PickAnimation.MAIN_GRIP, 0).mul(PickAnimation.SCALE)
                    .rotate(hit.tool()).add(rig.shoulder(1)).add(rig.arm(1));
            helper.assertTrue(tip.z < -15 && tip.y > 16 && tip.y < 24 && Math.abs(tip.x) < 4,
                    "第八刻镐尖应落在身前近地矿堆的位置");
            var air = new PickAnimation(false, .46f, side);
            helper.assertTrue(air.angle("right_leg", 0) > 1 && air.angle("body", 1) * side < -1,
                    "挥空时应抬腿、横扫，不能继续向下砸地");
        }
        helper.succeed();
    }
}
