package xbgd;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(Xbgd.ID)
@PrefixGameTestTemplate(false)
public final class DecorationCollisionGameTests {
    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void carpetSupportsFurnitureAndSmallDecorations(GameTestHelper helper) {
        var level = helper.getLevel();
        var pos = helper.absolutePos(BlockPos.ZERO).atY(250);
        var center = Vec3.atBottomCenterOf(pos);
        for (var p : BlockPos.betweenClosed(pos.offset(-2,-1,-2), pos.offset(2,-1,2)))
            level.setBlockAndUpdate(p, Blocks.STONE.defaultBlockState());
        var player = CreatureGameTests.mockPlayer(helper);
        try {
            var rug = Furniture.get(StarRewards.item("furn_452"));
            var desk = Furniture.get(StarRewards.item("maize_desk"));
            var lamp = Furniture.get(StarRewards.item("furn_83"));
            player.setPos(center.add(0, 0, -3));
            player.setYRot(0);
            player.setYHeadRot(0);
            player.setXRot((float)Math.toDegrees(Math.atan2(player.getEyeY()-pos.getY()-CarpetFurniture.HEIGHT, 3)));
            helper.assertTrue(Furniture.install(level,player,rug,center,3), "Could not lay carpet");
            var before = level.getBlockState(pos);
            var small = Placement.target(player, StarRewards.item("apple"));
            helper.assertTrue(small.valid() && small.point().y == pos.getY()+CarpetFurniture.HEIGHT, "Apple not on carpet");
            var apple = GroundParcel.decoration(level, StarRewards.item("apple"), small.point(), 0);
            level.addFreshEntity(apple);
            helper.assertTrue(Placement.fallDistance(apple, -.1) == 0, "Apple fell through rug");
            helper.assertTrue(!Furniture.target(player, lamp, 1).valid(), "Overwrote small decoration");
            apple.discard();
            for (int r = 0; r < 4; r++) {
                var aim = Furniture.target(player,desk,r);
                helper.assertTrue(aim.valid() && aim.point().y == center.y + CarpetFurniture.HEIGHT, "Desk preview " + r);
                var origin = desk.origin(aim.point(),r);
                helper.assertTrue(Furniture.install(level,player,desk,aim.point(),r), "Desk install " + r);
                helper.assertTrue(!Furniture.install(level,player,desk,aim.point(),r), "Replaced existing desk");
                var layers = (CarpetFurniture.Layers)level.getBlockEntity(origin);
                var copy = new CarpetFurniture.Layers(origin, level.getBlockState(origin));
                copy.loadWithComponents(layers.saveWithoutMetadata(level.registryAccess()), level.registryAccess());
                helper.assertTrue(copy.upper == desk.state(0,r) && copy.bottom == layers.bottom && CarpetFurniture.rug(copy.bottom),
                        "Layer orientation lost on reload");
                var move = DecorationMove.capture(level, new DecorationPickup.Target(origin,0));
                int turn = (r+1)%4;
                var rotated = Placement.target(player, move.item(), turn, move);
                helper.assertTrue(rotated.valid() && move.available(player), "Desk blocked its own rotation");
                helper.assertTrue(!move.place(player, new Placement.Request(Placement.MOVE, rotated.point().add(3,0,0), turn))
                        && move.available(player), "Invalid destination removed original desk");
                helper.assertTrue(move.place(player, new Placement.Request(Placement.MOVE, rotated.point(), turn))
                        && !move.available(player), "Overlapping rotation failed");
                FurnitureBlock.removeGroup(level,desk.origin(rotated.point(),turn),desk,turn);
                for (int i = 0; i < rug.cells().size(); i++) {
                    var p = rug.origin(center,3).offset(rug.cells().get(i).offset(3));
                    helper.assertTrue(level.getBlockState(p) == rug.state(i,3), "Damaged carpet at " + p);
                }
            }
            var target = Furniture.target(player,lamp,1);
            helper.assertTrue(target.valid() && Furniture.install(level,player,lamp,target.point(),1), "Lamp installation");
            player.setXRot(20);
            helper.assertTrue(pos.equals(LampBlock.target(player)), "Lamp target");
            LampBlock.use(player,new MealNetwork.LampRequest(pos,false));
            for (var cell : lamp.cells()) {
                var p = pos.offset(cell.offset(1));
                helper.assertTrue(!CarpetFurniture.top(level,p).getValue(LampBlock.LIT)
                        && level.getBlockState(p).getLightEmission(level,p)==0, "Lamp failed to switch off");
            }
            var state = CarpetFurniture.top(level,pos);
            ((FurnitureBlock)state.getBlock()).collect(player,pos,state);
            helper.assertTrue(level.getBlockState(pos)==before && level.isEmptyBlock(pos.above()), "Lamp lost carpet");
        } finally {
            ParcelActions.clear(player);
            level.getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void restoredBlockLiftsDecoration(GameTestHelper helper) {
        var level = helper.getLevel();
        var hole = helper.absolutePos(BlockPos.ZERO).atY(287);
        level.setBlockAndUpdate(hole.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(hole, Blocks.STONE.defaultBlockState());
        var base = Vec3.atBottomCenterOf(hole).add(1d / 6, 0, -1d / 6);
        var parcel = GroundParcel.decoration(level, Xbgd.SOUP.get().getDefaultInstance(), base.add(0, 1, 0), 1);
        helper.assertTrue(level.addFreshEntity(parcel), "Could not place test decoration");
        level.removeBlock(hole, false);
        helper.runAfterDelay(15, () -> {
            assertAt(helper, parcel, base);
            level.setBlockAndUpdate(hole, Blocks.STONE.defaultBlockState());
        });
        helper.runAfterDelay(18, () -> {
            assertAt(helper, parcel, base.add(0, 1, 0));
            level.removeBlock(hole, false);
        });
        helper.runAfterDelay(33, () -> {
            assertAt(helper, parcel, base);
            level.setBlockAndUpdate(hole, Blocks.STONE_SLAB.defaultBlockState());
        });
        helper.runAfterDelay(37, () -> {
            assertAt(helper, parcel, base.add(0, .5, 0));
            parcel.discard();
            helper.succeed();
        });
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void rotatedReefLiftsWhenOnlyItsEdgeOverlaps(GameTestHelper helper) {
        var level = helper.getLevel();
        var cell = helper.absolutePos(BlockPos.ZERO).atY(287);
        var base = Vec3.atBottomCenterOf(cell);
        var item = Xbgd.SHORE_REEF_SINGLE.get().getDefaultInstance();
        var wide = GroundParcel.decoration(level, item, base, 0);
        var narrow = GroundParcel.decoration(level, item, base, 1);
        level.setBlockAndUpdate(cell.east(), Blocks.STONE_SLAB.defaultBlockState());
        helper.assertTrue(Placement.embeddedLift(wide) == .5, "A block under the footprint edge should lift the reef");
        helper.assertTrue(Placement.embeddedLift(narrow) == 0, "An adjacent block outside the rotated footprint should not lift it");
        helper.succeed();
    }

    private static void assertAt(GameTestHelper helper, GroundParcel parcel, Vec3 expected) {
        helper.assertTrue(parcel.position().distanceToSqr(expected) < 1e-8 && parcel.getYRot() == 90,
                "Wrong decoration height or shifted horizontal anchor: " + parcel.position() + ", expected " + expected);
    }
}
