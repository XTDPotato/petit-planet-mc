package xbgd;

import com.google.gson.JsonParser;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.event.ModelEvent;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

final class CrabModel {
    private static final Map<String, Part> PARTS = loadParts();
    private final ItemStack specimen = new ItemStack(Xbgd.SPECIMEN.get());

    static void register(ModelEvent.RegisterAdditional event) {
        PARTS.values().forEach(part -> event.register(part.model));
    }

    void render(ShoreCrab crab, float partial, PoseStack pose, MultiBufferSource buffers, int light) {
        var walk = crab.walkAnimation;
        float speed = walk.speed(partial);
        float moving = MealArt.smooth((speed - 0.025f) / 0.38f);
        float running = MealArt.smooth((speed - 0.42f) / 0.48f);
        float phase = walk.position(partial) * 1.25f;
        float idle = (crab.tickCount + partial) * 0.22f + crab.getId();
        float sway = Mth.sin(phase * 2) * moving;

        pose.translate(0, (Math.abs(sway) * (0.24f + 0.22f * running)
                + (1 - moving) * 0.09f * Mth.sin(idle)) / 16f, 0);
        pose.mulPose(Axis.ZP.rotationDegrees(sway * (2 + 2 * running)));
        draw("carapace", pose, buffers, light);
        for (int side = -1; side <= 1; side += 2) {
            String prefix = side < 0 ? "left_" : "right_";
            for (int leg = 1; leg <= 4; leg++) {
                float step = phase + ((leg + (side > 0 ? 1 : 0)) % 2) * Mth.PI + leg * 0.18f;
                float lift = Math.max(0, Mth.sin(step));
                pose.pushPose();
                part(prefix + "leg_" + leg).rotate(pose, 0,
                        Mth.cos(step) * (12 + 12 * running) * moving,
                        side * lift * (14 + 11 * running) * moving);
                draw(prefix + "leg_" + leg, pose, buffers, light);
                pose.popPose();
            }
            float clawWave = Mth.sin(phase + (side > 0 ? Mth.PI : 0));
            pose.pushPose();
            part(prefix + "claw").rotate(pose, moving * (3 + 6 * running + clawWave * 5), 0, 0);
            draw(prefix + "claw", pose, buffers, light);
            float pinch = (1 - moving) * ((1 + Mth.sin(idle + side * 0.65f)) * 4.5f) + moving * 4;
            part(prefix + "pincer").rotate(pose, 0, side * pinch, 0);
            draw(prefix + "pincer", pose, buffers, light);
            pose.popPose();
        }
    }

    private static Part part(String name) {
        return PARTS.get(name);
    }

    private void draw(String name, PoseStack pose, MultiBufferSource buffers, int light) {
        var mc = Minecraft.getInstance();
        mc.getItemRenderer().render(specimen, ItemDisplayContext.NONE, false, pose, buffers, light,
                OverlayTexture.NO_OVERLAY, mc.getModelManager().getModel(part(name).model));
    }

    private static Map<String, Part> loadParts() {
        var parts = new HashMap<String, Part>();
        var stream = Objects.requireNonNull(CrabModel.class.getResourceAsStream("/assets/xbgd/animation/shore_crab_pivots.json"));
        try (var reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            JsonParser.parseReader(reader).getAsJsonObject().entrySet().forEach(entry -> {
                var xyz = entry.getValue().getAsJsonArray();
                var model = ModelResourceLocation.standalone(Xbgd.id("item/shore_crab/" + entry.getKey()));
                parts.put(entry.getKey(), new Part(model, xyz.get(0).getAsFloat() / 16,
                        xyz.get(1).getAsFloat() / 16, xyz.get(2).getAsFloat() / 16));
            });
        } catch (java.io.IOException exception) {
            throw new IllegalStateException("Could not load crab model pivots", exception);
        }
        return Map.copyOf(parts);
    }

    private record Part(ModelResourceLocation model, float x, float y, float z) {
        void rotate(PoseStack pose, float pitch, float yaw, float roll) {
            pose.translate(x, y, z);
            pose.mulPose(Axis.ZP.rotationDegrees(roll));
            pose.mulPose(Axis.YP.rotationDegrees(yaw));
            pose.mulPose(Axis.XP.rotationDegrees(pitch));
            pose.translate(-x, -y, -z);
        }
    }
}
