package xbgd;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.phys.AABB;
import static xbgd.OrchardTree.Species;

final class OrchardRenderer implements BlockEntityRenderer<OrchardTree.Root> {
    static final RenderType SURFACE = RenderType.entityCutout(InventoryMenu.BLOCK_ATLAS);
    private record Key(Species species, int stage, boolean snow, boolean autumn) {}
    private final Map<Key, OrchardMesh> trees = new HashMap<>();
    private final Map<Species, ItemStack> fruits = new java.util.EnumMap<>(Species.class);
    private final Map<Integer, OrchardMesh> scars = new HashMap<>();

    @Override public AABB getRenderBoundingBox(OrchardTree.Root root) {
        return new AABB(root.getBlockPos()).inflate(1.6, 0, 1.6).expandTowards(0, 3.5, 0);
    }

    @Override public void render(OrchardTree.Root root, float partial, PoseStack pose, MultiBufferSource buffers,
                                 int light, int overlay) {
        var level = root.getLevel();
        var state = root.getBlockState();
        if (level == null || !(state.getBlock() instanceof OrchardTree tree)) return;
        var pos = root.getBlockPos();
        int stage = state.getValue(OrchardTree.STAGE);
        int cuts = state.getValue(OrchardTree.CUTS);
        boolean snow = tree.species.snowyLeaves(WorldSeason.at(level.getDayTime()));
        int month = tree.species == Species.GINKGO ? java.time.LocalDate.now(MarketData.ZONE).getMonthValue() : 0;
        boolean autumn = tree.species == Species.GINKGO && (month >= 9 || month <= 2);
        var mesh = trees.computeIfAbsent(new Key(tree.species, stage, snow, autumn),
                k -> OrchardMesh.tree(k.species, k.stage, k.snow, k.autumn));
        pose.pushPose();
        pose.translate(.5, 0, .5);
        pose.pushPose();
        float age = level.getGameTime() - root.hitTime + partial;
        if (age >= 0 && age < 12) {
            float angle = (float)(Math.sin(age * 1.24) * 5.2 * Math.exp(-age * .24));
            var face = state.getValue(OrchardTree.FACE);
            pose.mulPose(Axis.XP.rotationDegrees(-face.getStepZ() * angle));
            pose.mulPose(Axis.ZP.rotationDegrees(face.getStepX() * angle));
        }
        var out = buffers.getBuffer(SURFACE);
        mesh.draw(pose.last(), out, light, overlay);
        if (stage == 2 && cuts > 0) {
            pose.pushPose();
            pose.mulPose(Axis.YP.rotationDegrees(-state.getValue(OrchardTree.FACE).toYRot()));
            scars.computeIfAbsent(4 * tree.species.ordinal() + cuts,
                    key -> OrchardMesh.scars(tree.species, cuts)).draw(pose.last(), out, light, overlay);
            pose.popPose();
        }
        // Only the hanging fruit follows the tree as it shakes.
        if (tree.species == Species.BAMBOO) pose.popPose();
        int remaining = OrchardTree.fruitCount(state);
        if (remaining > 0) {
            var fruit = fruits.computeIfAbsent(tree.species, Species::produce);
            for (int i=0; i<remaining; i++) {
                var base = tree.species.stems().get(i);
                pose.pushPose();
                pose.translate(base.x, base.y, base.z);
                renderProduce(fruit, pose, buffers, light, overlay);
                pose.popPose();
            }
        }
        if (tree.species != Species.BAMBOO) pose.popPose();
        pose.popPose();
    }

    static void renderProduce(ItemStack stack, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        var mc = Minecraft.getInstance();
        pose.scale(.74f, .74f, .74f);
        pose.translate(0, .5, 0);
        mc.getItemRenderer().renderStatic(stack, ItemDisplayContext.NONE, light, overlay, pose, buffers, mc.level, 0);
    }
}
