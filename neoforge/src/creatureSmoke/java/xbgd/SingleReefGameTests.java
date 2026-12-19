package xbgd;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(Xbgd.ID)
@PrefixGameTestTemplate(false)
public final class SingleReefGameTests {
    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void singleReefPlacementRotatesSupport(GameTestHelper helper) {
        var level = helper.getLevel();
        var floor = helper.absolutePos(BlockPos.ZERO).atY(287);
        var center = new Vec3(floor.getX() + 1d / 3, floor.getY() + 1, floor.getZ() + 1d / 3);
        for (var pos : BlockPos.betweenClosed(floor.offset(-1, 0, -1), floor.offset(1, 0, 0)))
            level.setBlockAndUpdate(pos, Blocks.STONE.defaultBlockState());

        var player = CreatureGameTests.mockPlayer(helper);
        player.setPos(center.add(0, 0, -2.5));
        player.setYRot(0);
        player.setXRot((float) Math.toDegrees(Math.atan2(player.getEyeY() - center.y, 2.5)));
        var item = Xbgd.SHORE_REEF_SINGLE.get().getDefaultInstance();
        player.setItemInHand(InteractionHand.MAIN_HAND, item);
        var arena = new AABB(center, center).inflate(3);
        try {
            for (int rotation = 0; rotation < 4; rotation++) {
                var target = Placement.target(player, item, rotation);
                helper.assertTrue(target.point().distanceToSqr(center) < 1e-8,
                        "Rotating moved the fractional anchor: " + rotation);
                helper.assertTrue(target.valid() == ((rotation & 1) == 0),
                        "Wrong footprint for the narrow platform: " + rotation);
            }
            Placement.confirm(player, new Placement.Request(Placement.REEF_MAIN_HAND, center, 1));
            helper.assertTrue(level.getEntitiesOfClass(GroundParcel.class, arena, GroundParcel::reef).isEmpty(),
                    "Server accepted a rotated reef with an unsupported edge");

            var valid = new Placement.Request(Placement.REEF_MAIN_HAND, center, 2);
            Placement.confirm(player, valid);
            Placement.confirm(player, valid);
            var reefs = level.getEntitiesOfClass(GroundParcel.class, arena, GroundParcel::reef);
            helper.assertTrue(reefs.size() == 1, "Server rejected valid rotation or allowed an overlapping reef");
            var reef = reefs.getFirst();
            helper.assertTrue(reef.position().distanceToSqr(center) < 1e-8 && Math.abs(reef.getYRot()) == 180
                            && reef.display().is(Xbgd.SHORE_REEF_SINGLE.get()),
                    "Placed reef lost its anchor, rotation, or item type");
        } finally {
            level.getEntitiesOfClass(GroundParcel.class, arena, GroundParcel::reef).forEach(GroundParcel::discard);
            level.getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void singleReefUsesLocalShrimpPool(GameTestHelper helper) {
        var level = helper.getLevel();
        var shore = helper.absolutePos(BlockPos.ZERO).atY(292);
        var water = shore.east(2).below();
        var tiger = ShoreSpecies.byId("shore_tiger_prawn");
        var coral = ShoreSpecies.byId("shore_banded_coral_shrimp");
        var islandShrimp = ShoreSpecies.byId("shore_hingebeak_shrimp");
        level.setBlockAndUpdate(shore.below(), Blocks.SAND.defaultBlockState());
        level.setBlockAndUpdate(water.below(), Blocks.STONE.defaultBlockState());
        helper.assertTrue(ReefHabitat.eligibleShrimp(level, shore).isEmpty(),
                "The small reef accepted a dry inland position");

        level.setBlockAndUpdate(water, Blocks.WATER.defaultBlockState());
        fillBiome(helper, water, "plains");
        helper.assertTrue(ReefHabitat.eligibleShrimp(level, shore).isEmpty(),
                "The small reef treated a local pond as a river bank");
        fillBiome(helper, water, "river");
        var shrimp = ReefHabitat.eligibleShrimp(level, shore);
        helper.assertTrue(shrimp.contains(tiger) && shrimp.contains(coral) && !shrimp.contains(islandShrimp)
                        && shrimp.contains(ShoreSpecies.byId("shore_scalloped_spiny_lobster"))
                        && shrimp.stream().noneMatch(LobsterCharge::applies)
                        && shrimp.stream().allMatch(ReefHabitat::canReside),
                "The river bank did not admit local shrimp or admitted an island exclusive: " + shrimp);

        level.setBlockAndUpdate(shore.below(), Blocks.STONE.defaultBlockState());
        shrimp = ReefHabitat.eligibleShrimp(level, shore);
        helper.assertTrue(!shrimp.contains(tiger) && shrimp.contains(coral),
                "The small reef ignored species-specific substrate restrictions");
        level.setBlockAndUpdate(shore, Blocks.STONE.defaultBlockState());
        helper.assertTrue(ReefHabitat.eligibleShrimp(level, shore).isEmpty(),
                "The small reef could spawn shrimp in an occupied opening");
        helper.succeed();
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void reefOpeningsFollowModelAndRotation(GameTestHelper helper) {
        var single = Xbgd.SHORE_REEF_SINGLE.get().getDefaultInstance();
        var triple = Xbgd.SHORE_REEF_TRIPLE.get().getDefaultInstance();
        var low = Xbgd.SHORE_REEF_LOW.get().getDefaultInstance();
        var cap = Xbgd.SHORE_REEF_CAP.get().getDefaultInstance();
        var point = new Vec3(5.375, 100, 7.125);
        helper.assertTrue(ReefHabitat.holeCount(single) == 1 && ReefHabitat.holeCount(triple) == 3
                        && ReefHabitat.holeCount(low) == 2 && ReefHabitat.holeCount(cap) == 3,
                "Unexpected reef cavity count");
        assertOpening(helper, single, point, 180, 0, 0, .43);
        assertOpening(helper, single, point, 90, 0, .43, 0);
        assertOpening(helper, triple, point, 180, 0, 0, -.82);
        assertOpening(helper, triple, point, 180, 1, .82, -.25);
        assertOpening(helper, triple, point, 180, 2, 0, .82);
        assertOpening(helper, triple, point, 90, 0, -.82, 0);
        assertOpening(helper, triple, point, 90, 1, -.25, -.82);
        assertOpening(helper, triple, point, 90, 2, .82, 0);
        var size = DecorationSize.of(triple);
        var lowSize = DecorationSize.of(low);
        var capSize = DecorationSize.of(cap);
        double[][] offsets = {{3d/16, -10d/16}, {-12d/16, -1d/16}};
        double[][] capOffsets = {{.25, -.75}, {.75, 0}, {-.25, .75}};
        for (int rotation = 0; rotation < 4; rotation++) {
            helper.assertTrue(size.width(rotation) == 2 && size.depth(rotation) == 2,
                    "The triple reef lost its 2x2 footprint");
            helper.assertTrue(lowSize.width(rotation) == 2 && lowSize.depth(rotation) == 2,
                    "The stacked reef lost its 2x2 footprint");
            helper.assertTrue(capSize.width(rotation) == 2 && capSize.depth(rotation) == 2 && capSize.height() == 1.75,
                    "The broadcap reef disagrees with its modeled dimensions");
            for (int hole = 0; hole < offsets.length; hole++) {
                var offset = offsets[hole];
                assertOpening(helper, low, point, 180 - rotation * 90, hole, offset[0], offset[1]);
                offsets[hole] = new double[]{offset[1], -offset[0]};
            }
            for (int hole = 0; hole < capOffsets.length; hole++) {
                var offset = capOffsets[hole];
                assertOpening(helper, cap, point, 180 - rotation * 90, hole, offset[0], offset[1]);
                capOffsets[hole] = new double[]{offset[1], -offset[0]};
            }
        }
        helper.succeed();
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void naturalReefsNeedDrySandAndOpenOcean(GameTestHelper helper) {
        var level = helper.getLevel();
        var chunk = new ChunkPos(helper.absolutePos(BlockPos.ZERO));
        var floor = new BlockPos(chunk.getBlockX(8), 299, chunk.getBlockZ(8));
        var point = new Vec3(floor.getX(), floor.getY() + 1, floor.getZ());
        var size = DecorationSize.of(Xbgd.SHORE_REEF_TRIPLE.get().getDefaultInstance());
        for (var cell : BlockPos.betweenClosed(floor.offset(-1, 0, -1), floor))
            level.setBlockAndUpdate(cell, Blocks.SAND.defaultBlockState());
        var water = floor.east(3);
        level.setBlockAndUpdate(water.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(water, Blocks.WATER.defaultBlockState());
        fillBiome(helper, water, "river");
        helper.assertTrue(!ReefWorldgen.canPlace(level, chunk, point, size, 0), "Reef generated at a river");
        fillBiome(helper, water, "ocean");
        helper.assertTrue(ReefWorldgen.canPlace(level, chunk, point, size, 0), "Rejected a flat open sandy coast");
        level.setBlockAndUpdate(floor, Blocks.STONE.defaultBlockState());
        helper.assertTrue(!ReefWorldgen.canPlace(level, chunk, point, size, 0), "Accepted a partially rocky coast");
        level.setBlockAndUpdate(floor, Blocks.SAND.defaultBlockState());
        level.setBlockAndUpdate(floor.above(4), Blocks.STONE.defaultBlockState());
        helper.assertTrue(!ReefWorldgen.canPlace(level, chunk, point, size, 0), "Accepted a covered coast");
        helper.succeed();
    }

    private static void assertOpening(GameTestHelper helper, net.minecraft.world.item.ItemStack item,
                                      Vec3 center, float yaw, int index, double dx, double dz) {
        var expected = center.add(dx, .04, dz);
        helper.assertTrue(ReefHabitat.opening(item, center, yaw, index).distanceToSqr(expected) < 1e-10,
                "Reef cavity disagrees with the model at slot " + index + " and yaw " + yaw);
    }

    static void fillBiome(GameTestHelper helper, BlockPos pos, String biome) {
        var level = helper.getLevel();
        var server = level.getServer();
        var source = server.createCommandSourceStack().withLevel(level).withSuppressedOutput();
        var min = "%d %d %d".formatted(pos.getX() - 4, pos.getY() - 4, pos.getZ() - 4);
        var max = "%d %d %d".formatted(pos.getX() + 4, pos.getY() + 4, pos.getZ() + 4);
        server.getCommands().performPrefixedCommand(source, "fillbiome " + min + " " + max + " minecraft:" + biome);
        helper.assertTrue(level.getBiome(pos).is(ResourceLocation.withDefaultNamespace(biome)),
                "Could not set test water biome: " + biome);
    }
}
