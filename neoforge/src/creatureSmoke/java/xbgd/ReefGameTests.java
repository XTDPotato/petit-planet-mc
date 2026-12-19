package xbgd;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(Xbgd.ID)
@PrefixGameTestTemplate(false)
public final class ReefGameTests {
    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty", timeoutTicks = 160)
    public static void reefPlacementAndResidents(GameTestHelper helper) {
        var level = helper.getLevel();
        var floor = helper.absolutePos(BlockPos.ZERO).atY(283);
        var center = new Vec3(floor.getX() + 1d / 3, floor.getY() + 1, floor.getZ() + 2d / 3);
        for (var pos : BlockPos.betweenClosed(floor.offset(-3, 0, -3), floor.offset(3, 0, 3))) {
            level.setBlockAndUpdate(pos.below(), Blocks.SANDSTONE.defaultBlockState());
            level.setBlockAndUpdate(pos, Blocks.SAND.defaultBlockState());
        }
        var player = CreatureGameTests.mockPlayer(helper);
        player.setPos(center.add(0, 0, -2.5));
        player.setNoGravity(true);
        player.setYRot(0);
        player.setXRot((float) Math.toDegrees(Math.atan2(player.getEyeY() - center.y, 2.5)));
        var item = Xbgd.SHORE_REEF.get().getDefaultInstance();
        player.setItemInHand(InteractionHand.MAIN_HAND, item);
        var request = new Placement.Request(Placement.REEF_MAIN_HAND, center, 1);
        var arena = new AABB(center, center).inflate(4);
        var survivor = new net.minecraft.server.level.ServerPlayer(level.getServer(), level,
                new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "reef-survival-test"),
                net.minecraft.server.level.ClientInformation.createDefault());
        helper.assertTrue(!survivor.isCreative() && !GroundParcel.decorate(survivor, item, center, 1),
                "Survival could create a reef decoration");
        player.setGameMode(GameType.CREATIVE);

        var corner = floor.offset(1, 0, 1);
        level.setBlockAndUpdate(corner, Blocks.AIR.defaultBlockState());
        helper.assertTrue(!Placement.target(player, item).valid(), "Partially unsupported reef can be placed");
        level.setBlockAndUpdate(corner, Blocks.SAND.defaultBlockState());
        level.setBlockAndUpdate(corner.above(), Blocks.STONE.defaultBlockState());
        helper.assertTrue(!Placement.target(player, item).valid(), "Occupied corner did not block the reef");
        level.setBlockAndUpdate(corner.above(), Blocks.AIR.defaultBlockState());
        var target = Placement.target(player, item);
        helper.assertTrue(target.valid() && target.point().distanceToSqr(center) < .0001,
                "Multi-cell reef lost its fine placement offset");
        Placement.confirm(player, request);
        Placement.confirm(player, request);
        var reefs = level.getEntitiesOfClass(GroundParcel.class, arena, GroundParcel::reef);
        helper.assertTrue(reefs.size() == 1, "Reef was not placed or a duplicate overlaps it");
        var reef = reefs.getFirst();
        var north = ReefHabitat.opening(center, 90, 0);
        var west = ReefHabitat.opening(center, 90, 1);
        helper.assertTrue(north.x < center.x && west.z > center.z
                        && Math.abs(north.z - center.z) < .001 && Math.abs(west.x - center.x) < .001,
                "Quarter turn did not rotate the two cavity coordinates");
        helper.assertTrue(!ReefHabitat.spawn(reef, level, 0, 0), "Double reef bypassed the bank check");
        var water = floor.offset(-1, 0, 2);
        level.setBlockAndUpdate(water, Blocks.WATER.defaultBlockState());
        SingleReefGameTests.fillBiome(helper, water, "ocean");
        player.setPos(center.add(0, 0, -3));
        helper.assertTrue(!ReefHabitat.spawn(reef, level, 0, .35f)
                        && ReefHabitat.spawn(reef, level, 0, .349f), "Reef ignored its occupancy roll");
        helper.assertTrue(ReefHabitat.spawn(reef, level, 1, 0)
                        && !ReefHabitat.spawn(reef, level, 0, 0), "Expected one resident per occupied hole");
        var prawns = level.getEntitiesOfClass(ShoreCrab.class, arena, ShoreCrab::reefResident);
        helper.assertTrue(prawns.size() == 2, "Wrong resident count: " + prawns.size());
        var prawn = prawns.stream().filter(crab -> crab.position().distanceToSqr(north) < .001)
                .findFirst().orElseThrow();
        var other = prawns.getFirst() == prawn ? prawns.getLast() : prawns.getFirst();
        helper.assertTrue(other.position().distanceToSqr(west) < .001, "Residents spawned in the same opening");
        other.discard();
        helper.assertTrue(!ReefHabitat.spawn(reef, level, 1, 0), "Vacated opening skipped its cooldown");
        int settled = ReefHabitat.EXTEND_TICKS + 3;
        helper.runAfterDelay(settled, () -> {
            player.setShiftKeyDown(true);
            player.setPos(north.add(-1.1, 0, 0));
            player.setYRot(-90);
        });
        helper.runAfterDelay(settled + 5, () -> {
            helper.assertTrue(prawn.isPickable() && ShoreCapture.reachable(player, prawn)
                    && prawn.position().distanceToSqr(north) < .001, "Quiet approach blocked a catch or resident wandered");
            player.setShiftKeyDown(false);
        });
        int hidden = settled + 6 + ReefHabitat.RETRACT_TICKS;
        helper.runAfterDelay(hidden, () -> {
            helper.assertTrue(prawn.isBurrowed() && !prawn.isPickable() && !ShoreCapture.reachable(player, prawn)
                    && prawn.burrowAge(0) < 0, "Resident stayed catchable or entered the sand burrow timer");
            var tag = new CompoundTag();
            prawn.addAdditionalSaveData(tag);
            var copy = prawn.species().entity.get().create(level);
            copy.readAdditionalSaveData(tag);
            copy.retreatIntoReef(false);
            helper.assertTrue(copy.reefResident() && copy.isBurrowed(), "Reload erased the reef or quiet period");
        });
        int leave = hidden + ReefHabitat.QUIET_TICKS + 4;
        helper.runAfterDelay(leave, () -> {
            helper.assertTrue(prawn.isBurrowed(), "Resident reappeared while a player remained nearby");
            player.setShiftKeyDown(true);
        });
        helper.runAfterDelay(leave + ReefHabitat.QUIET_TICKS - 3,
                () -> helper.assertTrue(prawn.isBurrowed(), "Resident skipped its quiet period"));
        helper.runAfterDelay(leave + ReefHabitat.QUIET_TICKS + ReefHabitat.EXTEND_TICKS / 2, () -> {
            helper.assertTrue(prawn.reefExposure(0) > 0 && prawn.reefExposure(0) < 1 && !prawn.isPickable(),
                    "Resident skipped its slow return or became catchable early");
        });
        helper.runAfterDelay(leave + ReefHabitat.QUIET_TICKS + ReefHabitat.EXTEND_TICKS + 2, () -> {
            helper.assertTrue(ShoreCapture.reachable(player, prawn) && prawn.position().distanceToSqr(north) < .001,
                    "The same specimen did not return to its original opening");
            helper.assertTrue(level.getEntitiesOfClass(ShoreCrab.class, arena, ShoreCrab::reefResident).size() == 1,
                    "Reef refilled a resident slot immediately");
            reef.discard();
            helper.assertTrue(!prawn.isAlive(), "Removing the reef orphaned its resident");
            level.getServer().getPlayerList().remove(player);
            helper.succeed();
        });
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void shrimpPeeksOutAndBacksIntoTheReef(GameTestHelper helper) {
        helper.assertTrue(CreatureClips.position(ReefHabitat.PEEK, "body", .58f, 2)
                        < CreatureClips.position(ReefHabitat.PEEK, "body", 0, 2)
                        && CreatureClips.position(ReefHabitat.HIDE, "body", 1, 2) > 7
                        && CreatureClips.position(ReefHabitat.HIDE, "body", 1, 1) == 0,
                "Reef animation should move along the opening, not into the ground");
        helper.succeed();
    }
}
