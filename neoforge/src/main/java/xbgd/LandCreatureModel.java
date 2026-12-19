package xbgd;

import com.google.gson.Gson;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;

final class LandCreatureModel {
    private record Part(String name, float[] pivot, boolean glow, float[][] faces) {}
    private record Mesh(ResourceLocation texture, Part[] parts) {}

    private static final Map<String, Mesh> MODELS = new HashMap<>();
    private static final float[][] COASTAL_SPRITE = {{0, 0, 1, -.5f, 0, 0, 0, 1, .5f, 0, 0, 1, 1,
            .5f, 1, 0, 1, 0, -.5f, 1, 0, 0, 0}};

    private static Mesh load(String id) {
        var stream = LandCreatureModel.class.getResourceAsStream("/assets/xbgd/mesh/creature/" + id + ".json");
        if (stream == null && id.startsWith("shore_")) return new Mesh(texture(id), new Part[0]);
        try (var reader = new InputStreamReader(Objects.requireNonNull(
                stream, id), StandardCharsets.UTF_8)) {
            return new Mesh(texture(id), new Gson().fromJson(reader, Part[].class));
        } catch (java.io.IOException ex) {
            throw new IllegalStateException("Could not read creature model " + id, ex);
        }
    }

    private static Mesh loadReef(String id) {
        try (var reader = new InputStreamReader(Objects.requireNonNull(
                LandCreatureModel.class.getResourceAsStream("/assets/xbgd/mesh/" + id + ".json"), id),
                StandardCharsets.UTF_8)) {
            return new Mesh(Xbgd.id("textures/block/" + id + ".png"), new Gson().fromJson(reader, Part[].class));
        } catch (java.io.IOException ex) {
            throw new IllegalStateException("Could not read reef model " + id, ex);
        }
    }

    static void renderReef(ItemStack stack, PoseStack pose, MultiBufferSource buffers, int light) {
        String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
        var mesh = MODELS.computeIfAbsent(id, LandCreatureModel::loadReef);
        var vertices = buffers.getBuffer(RenderType.entityCutout(mesh.texture));
        for (var part : mesh.parts) draw(part.faces, pose, vertices, light, -1);
    }

    static ResourceLocation texture(String id) {
        return Xbgd.id(id.startsWith("bug_") ? "textures/item/land/" + id + "_skin.png"
                : "textures/entity/shore/" + id + ".png");
    }

    static boolean hasModel(ShoreSpecies species) {
        return MODELS.computeIfAbsent(species.id, LandCreatureModel::load).parts.length > 0;
    }

    static void render(ShoreSpecies species, PoseStack pose, MultiBufferSource buffers, int light) {
        render(species, pose, buffers, light, 0, 0, false, false);
    }

    static void render(ShoreSpecies species, PoseStack pose, MultiBufferSource buffers, int light,
                       float age, float stride, boolean flying, boolean climbing) {
        render(species, pose, buffers, light, age, stride, flying, climbing, -1, false);
    }

    static void render(ShoreSpecies species, PoseStack pose, MultiBufferSource buffers, int light,
                       float age, float stride, boolean flying, boolean climbing, float action, boolean fleeing) {
        var mesh = MODELS.computeIfAbsent(species.id, LandCreatureModel::load);
        if (LobsterCharge.applies(species) && action >= 0) {
            pose.translate(0, CreatureClips.position(LobsterCharge.CLIP, "body", action, 1) / 16,
                    CreatureClips.position(LobsterCharge.CLIP, "body", action, 2) / 16);
            pose.mulPose(Axis.XP.rotationDegrees(CreatureClips.rotation(LobsterCharge.CLIP, "body", action, 0)));
        }
        if (species.motion == ShoreMotion.FEIGN_CRAB && action >= 0) {
            pose.translate(0, .06, 0);
            pose.mulPose(Axis.XP.rotationDegrees(coastal("feign", "body", action, 0)));
            pose.translate(0, -.06, 0);
            stride = 0;
        }
        float[] prawnJoint = null;
        if (species.motion == ShoreMotion.TIGER_PRAWN && (action >= 0 || fleeing)) {
            for (var part : mesh.parts) {
                if (part.name.equals("abdomen")) {
                    prawnJoint = part.pivot;
                    break;
                }
            }
        }
        var vertices = buffers.getBuffer(RenderType.entityCutout(mesh.texture));
        for (var part : mesh.parts) {
            pose.pushPose();
            if (prawnJoint != null) animateTigerPrawn(part, pose, prawnJoint, age, stride, action, fleeing);
            else animate(species, part, pose, age, stride, flying, climbing, action, fleeing);
            draw(part.faces, pose, vertices, light, -1);
            pose.popPose();
        }
        if (ClientFishing.isIrisShadowPass()) return;
        int pulse = Math.round(140 + 105 * wave(age * .18f));
        int tint = 0xFF000000 | pulse << 16 | pulse << 8 | pulse;
        for (var part : mesh.parts) if (part.glow) {
            draw(part.faces, pose, buffers.getBuffer(RenderType.eyes(mesh.texture)), LightTexture.FULL_BRIGHT, tint);
        }
    }

    static void renderPrawnBurrow(ShoreSpecies species, PoseStack pose, MultiBufferSource buffers, int light,
                                  String clip, float phase) {
        var mesh = MODELS.computeIfAbsent(species.id, LandCreatureModel::load);
        var vertices = buffers.getBuffer(RenderType.entityCutout(mesh.texture));
        for (var part : mesh.parts) {
            String bone = part.name.startsWith("tail") ? "tail"
                    : part.name.startsWith("abdomen") ? "abdomen"
                    : part.name.startsWith("antenna") ? "antenna"
                    : part.name.startsWith("leg_") ? "leg" : "body";
            pose.pushPose();
            if (!bone.equals("body")) {
                var pivot = part.pivot;
                rotate(pose, pivot[0], pivot[1], pivot[2], CreatureClips.rotation(clip, bone, phase, 0), 0, 0);
            }
            draw(part.faces, pose, vertices, light, -1);
            pose.popPose();
        }
    }

    private static void animate(ShoreSpecies species, Part part, PoseStack pose, float age, float stride,
                                boolean flying, boolean climbing, float action, boolean fleeing) {
        String name = part.name;
        var motion = species.motion;
        if (action >= 0 && LobsterCharge.applies(species) && !name.startsWith("leg_")) {
            String bone = name.startsWith("abdomen") ? "abdomen" : name.startsWith("tail") ? "tail"
                    : name.startsWith("antenna") ? "antenna" : name;
            if (bone.equals("claw_left") || bone.equals("claw_right")) bone += "_big";
            var p = part.pivot;
            rotate(pose, p[0], p[1], p[2], CreatureClips.rotation(LobsterCharge.CLIP, bone, action, 0),
                    CreatureClips.rotation(LobsterCharge.CLIP, bone, action, 1),
                    CreatureClips.rotation(LobsterCharge.CLIP, bone, action, 2));
            return;
        }
        if (motion == ShoreMotion.FEIGN_CRAB && action >= 0) age = 0;
        float x = 0, y = 0, z = 0;
        if (flying && name.startsWith("wing_")) {
            float hz = switch (species.landGroup()) {
                case "2" -> .29f;
                case "4" -> .22f;
                case "7" -> .41f;
                default -> .34f;
            };
            float lift = "4".equals(species.landGroup()) ? 1.62f : 1;
            z = CreatureClips.rotation("animation.creature.flight", name, age * hz, 2) * lift;
        } else if (climbing && name.startsWith("wing_")) {
            z = CreatureClips.rotation("animation.creature.trunk", name, age * .095f, 2) * stride;
        } else if (name.startsWith("leg_") || name.startsWith("left_leg_") || name.startsWith("right_leg_")) {
            boolean left = name.startsWith("left") || name.startsWith("leg_l") || name.endsWith("l");
            boolean alternate = name.endsWith("ml") || name.endsWith("mr") || name.endsWith("2") || name.endsWith("4");
            if (species.grasshopper() && action >= 0 && (name.equals("leg_rl") || name.equals("leg_rr"))) {
                x = CreatureClips.rotation("animation.creature.grasshop", "hind_leg", action, 0);
            } else if (flying) z = left ? 12 : -12;
            else {
                boolean paddle = motion == ShoreMotion.SWIM_CRAB && action >= 0;
                boolean scuttle = !paddle && motion != null && motion.sideWalk();
                float pace = climbing ? .095f : scuttle ? (fleeing ? .27f : .16f) : (fleeing ? .20f : .14f);
                float phase = (paddle ? action * 3 : age * pace)
                        + (left == alternate ? .5f : 0);
                String clip = climbing ? "animation.creature.trunk" : paddle ? "animation.shore.paddle"
                        : scuttle ? "animation.shore.scuttle" : "animation.creature.step";
                String bone = left ? "left_leg" : "right_leg";
                float strength = paddle ? (name.endsWith("4") ? 1 : .42f) : stride;
                y = CreatureClips.rotation(clip, bone, phase, 1) * strength * (species.land() ? 1 : 1.18f);
                z = CreatureClips.rotation(clip, bone, phase, 2) * strength;
            }
        } else if (name.startsWith("tail") || motion != null && name.startsWith("abdomen")) {
            if (species.land()) y = wave(age * .095f) * stride * 15;
            else if (motion == ShoreMotion.HOP_SHRIMP && action >= 0)
                x = coastal("hop", "tail", action, 0);
            else x = coastal("tail", "tail", age * (fleeing ? .19f : .09f), 0)
                    * (fleeing ? 1 : .4f * stride) * (name.startsWith("tail") ? 1 : .45f);
        } else if (!species.land() && (name.startsWith("claw_") || name.startsWith("raptor_"))) {
            boolean left = name.contains("_left");
            y = (left ? 1 : -1) * (5 + 8 * stride)
                    * Math.max(0, wave(age * .05f + (left ? 0 : .5f)));
            if (motion == ShoreMotion.FIDDLER && name.endsWith("_big") && action >= 0)
                x = coastal("signal", "claw", action, 0);
            if (motion == ShoreMotion.MANTIS && action >= 0)
                x = coastal("strike", "raptor", action, 0);
        } else if (motion == ShoreMotion.FIDDLER && name.equals("arm_right") && action >= 0) {
            x = coastal("signal", "claw", action, 0) * .5f;
        } else if (!species.land() && name.equals("shell_lid")) {
            x = motion == ShoreMotion.SCALLOP && action >= 0 ? coastal("clap", "shell_lid", action, 0)
                    : coastal("filter", "shell_lid", age * .021f, 0);
        } else if (!species.land() && name.startsWith("arm_") && Character.isDigit(name.charAt(name.length() - 1))) {
            x = coastal("creep", "appendage", age * .04f + (name.hashCode() & 7) / 8f, 0) * (1 + stride);
        } else if (name.startsWith("antenna") || name.startsWith("stalk") || name.contains("eyestalk")) {
            z = wave(age * .045f + (name.contains("left") ? 0 : .4f)) * 8;
        } else if (name.startsWith("spine_")) {
            x = coastal("creep", "appendage", age * .035f + (name.hashCode() & 7) / 8f, 0) * (1 + stride);
        } else if (name.equals("body_foot") || name.equals("foot")) {
            x = coastal("creep", "appendage", age * .06f, 0) * stride * 2;
        }
        rotate(pose, part.pivot[0], part.pivot[1], part.pivot[2], x, y, z);
    }

    private static void animateTigerPrawn(Part part, PoseStack pose, float[] joint, float age, float stride,
                                          float guardAge, boolean fleeing) {
        String clip = fleeing ? "prawn_retreat" : "prawn_guard";
        float phase = fleeing ? age * .165f : guardAge / 54;
        float strength = fleeing ? .45f + .55f * stride : MealArt.smooth(guardAge / 7);
        String name = part.name;
        boolean abdomen = name.equals("abdomen");
        String bodyBone = abdomen || name.startsWith("tail") ? "abdomen" : "thorax";
        rotate(pose, joint[0], joint[1], joint[2], coastal(clip, bodyBone, phase, 0) * strength, 0, 0);
        if (abdomen || name.equals("thorax")) return;
        String bone = switch (name) {
            case "leg_l1" -> "foreleg_left";
            case "leg_r1" -> "foreleg_right";
            case "leg_l2", "leg_l3" -> "leg_left";
            case "leg_r2", "leg_r3" -> "leg_right";
            default -> name;
        };
        if (fleeing && (name.endsWith("l2") || name.endsWith("r3"))) phase += .5f;
        var p = part.pivot;
        rotate(pose, p[0], p[1], p[2], coastal(clip, bone, phase, 0) * strength,
                coastal(clip, bone, phase, 1) * strength, coastal(clip, bone, phase, 2) * strength);
    }

    private static void rotate(PoseStack pose, float px, float py, float pz, float x, float y, float z) {
        if (x == 0 && y == 0 && z == 0) return;
        pose.translate(px, py, pz);
        if (z != 0) pose.mulPose(Axis.ZP.rotationDegrees(z));
        if (y != 0) pose.mulPose(Axis.YP.rotationDegrees(y));
        if (x != 0) pose.mulPose(Axis.XP.rotationDegrees(x));
        pose.translate(-px, -py, -pz);
    }

    private static float coastal(String clip, String bone, float phase, int axis) {
        return CreatureClips.rotation("animation.shore." + clip, bone, phase, axis);
    }

    private static float wave(float phase) {
        return (float)Math.sin(phase * Math.TAU);
    }

    static void renderCoastalSprite(ShoreSpecies species, PoseStack pose, MultiBufferSource buffers, int light) {
        var texture = Xbgd.id("textures/item/" + species.id + "_icon.png");
        draw(COASTAL_SPRITE, pose,
                buffers.getBuffer(RenderType.entityCutoutNoCull(texture)), light, -1);
    }

    static void renderEscapingShell(ShoreSpecies species, PoseStack pose, MultiBufferSource buffers,
                                    int light, float opacity) {
        var mesh = MODELS.computeIfAbsent(species.id, LandCreatureModel::load);
        int color = Math.round(opacity * 255) << 24 | 0x00FFFFFF;
        if (mesh.parts.length == 0) {
            var texture = Xbgd.id("textures/item/" + species.id + "_icon.png");
            var type = opacity == 1 ? RenderType.entityCutoutNoCull(texture) : RenderType.entityTranslucent(texture, false);
            draw(COASTAL_SPRITE, pose, buffers.getBuffer(type), light, color);
            return;
        }
        var type = opacity == 1 ? RenderType.entityCutout(mesh.texture) : RenderType.entityTranslucent(mesh.texture, false);
        var vertices = buffers.getBuffer(type);
        for (var part : mesh.parts) draw(part.faces, pose, vertices, light, color);
    }

    private static void draw(float[][] faces, PoseStack pose, com.mojang.blaze3d.vertex.VertexConsumer vertices,
                             int light, int color) {
        var part = pose.last();
        for (var f : faces) {
            for (int i = 3; i < f.length; i += 5) {
                vertices.addVertex(part, f[i], f[i + 1], f[i + 2]).setUv(f[i + 3], f[i + 4])
                        .setColor(color).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light)
                        .setNormal(part, f[0], f[1], f[2]);
            }
        }
    }
}
