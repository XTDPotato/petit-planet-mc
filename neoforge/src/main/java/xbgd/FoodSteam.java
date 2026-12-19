package xbgd;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

final class FoodSteam {
    private static final TagKey<Item> HOT_TEA = TagKey.create(Registries.ITEM, Xbgd.id("carry/hot_tea"));
    private static final TagKey<Item> CUP = TagKey.create(Registries.ITEM, Xbgd.id("carry/cup"));
    private static final TagKey<Item> CUP_HANDLE = TagKey.create(Registries.ITEM, Xbgd.id("carry/cup_handle"));
    private static final RenderType MIST = RenderType.entityTranslucent(
            Xbgd.id("textures/effect/tea_steam.png"));

    static void render(ItemStack item, float age, float opacity, PoseStack pose,
                       MultiBufferSource buffers, int light) {
        if (opacity <= 0) return;
        boolean cup = item.is(CUP);
        if (cup ? !item.is(HOT_TEA) : MealState.Meal.of(item) == null) return;
        var vertices = buffers.getBuffer(MIST);
        boolean handled = cup && item.is(CUP_HANDLE);
        float centerX = handled ? -1.1f / 16 : 0;
        float surface;
        if (cup) {
            surface = handled ? .105f : .33f;
        } else {
            var size = DecorationSize.of(item);
            surface = item.is(Xbgd.SOUP.get()) ? (6.21f - 8) / 16
                    : (float)((size.height() - size.bottom()) / size.scale()) - .07f;
        }
        for (int i = 0; i < 3; i++) {
            float phase = Mth.frac(age / 32 + i / 3f);
            float x = centerX + (cup ? .058f : .13f) * Mth.sin(age * .073f + 2.2f * i);
            float z = (cup ? .047f : .12f) * Mth.cos(age * .052f + 2.1f * i);
            float y = surface + (cup ? .29f : .44f) * phase;
            float width = (cup ? .072f : .125f) + .064f * phase;
            float height = (cup ? .15f : .21f) + .09f * phase;
            int alpha = Math.round((cup ? 102 : 145) * opacity * Mth.sin(phase * Mth.PI));
            for (int plane = 0; plane < 2; plane++) {
                float dx = plane == 0 ? width : 0;
                float dz = plane == 0 ? 0 : width;
                vertex(vertices, pose.last(), x-dx, y, z-dz, 0, 1, alpha, light);
                vertex(vertices, pose.last(), x+dx, y, z+dz, 1, 1, alpha, light);
                vertex(vertices, pose.last(), x+dx, y+height, z+dz, 1, 0, alpha, light);
                vertex(vertices, pose.last(), x-dx, y+height, z-dz, 0, 0, alpha, light);
            }
        }
    }

    private static void vertex(VertexConsumer vertices, PoseStack.Pose pose, float x, float y, float z,
                               float u, float v, int alpha, int light) {
        vertices.addVertex(pose, x, y, z).setColor(255, 255, 255, alpha).setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, 0, 1, 0);
    }
}
