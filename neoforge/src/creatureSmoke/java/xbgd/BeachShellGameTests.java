package xbgd;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(Xbgd.ID)
@PrefixGameTestTemplate(false)
public final class BeachShellGameTests {
    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void shellVariantsNeedSupport(GameTestHelper helper) {
        var level = helper.getLevel();
        var pos = helper.absolutePos(BlockPos.ZERO).atY(311);
        for (boolean spiral : List.of(false, true)) {
            var shell = BeachShell.BLOCK.get().defaultBlockState().setValue(BeachShell.SPIRAL, spiral);
            level.setBlockAndUpdate(pos.below(), Blocks.SANDSTONE.defaultBlockState());
            level.setBlockAndUpdate(pos, shell);
            var bounds = shell.getShape(level, pos).bounds();
            helper.assertTrue(level.getBlockState(pos) == shell && shell.getCollisionShape(level, pos).isEmpty()
                    && bounds.minY == 0 && bounds.maxY == (spiral ? 3 : 2) / 16d
                    && bounds.maxX - bounds.minX == (spiral ? 7 : 9) / 16d
                    && bounds.maxZ - bounds.minZ == (spiral ? 6 : 7) / 16d, "Wrong shell outline or collision");
            level.removeBlock(pos.below(), false);
            helper.assertTrue(level.isEmptyBlock(pos) && !shell.canSurvive(level, pos),
                    "Unsupported shell stayed suspended");
        }
        helper.succeed();
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void shellOccupancyIsThreeInTen(GameTestHelper helper) {
        var expected = RandomSource.create(917513L);
        var actual = RandomSource.create(917513L);
        int seen = 0;
        for (int i = 0; i < 128; i++) {
            int roll = expected.nextInt(10);
            seen |= 1 << roll;
            helper.assertTrue(BeachShell.inhabited(actual) == (roll < 3), "Wrong occupancy at roll " + roll);
        }
        helper.assertTrue(seen == 0x3ff, "The seed did not cover all ten occupancy outcomes");
        helper.succeed();
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void beachShellNeedsOceanAndRevealsLocalGuest(GameTestHelper helper) {
        var level = helper.getLevel();
        var pos = helper.absolutePos(BlockPos.ZERO).atY(316);
        var water = pos.east(2).below();
        var spawning = level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING);
        boolean previous = spawning.get();
        try {
            spawning.set(true, level.getServer());
            level.setBlockAndUpdate(pos.below(2), Blocks.SANDSTONE.defaultBlockState());
            level.setBlockAndUpdate(pos.below(), Blocks.SAND.defaultBlockState());
            helper.assertTrue(!BeachShell.canWashUp(level, pos) && !BeachShell.reveal(level, pos),
                    "A dry inland shell produced a guest");
            level.setBlockAndUpdate(water.below(), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(water, Blocks.WATER.defaultBlockState());
            SingleReefGameTests.fillBiome(helper, water, "river");
            helper.assertTrue(!BeachShell.canWashUp(level, pos), "Shell washed up beside a river");
            SingleReefGameTests.fillBiome(helper, water, "ocean");
            helper.assertTrue(BeachShell.canWashUp(level, pos), "Open sandy coast rejected a shell");
            level.setBlockAndUpdate(pos.west().below(), Blocks.SANDSTONE.defaultBlockState());
            level.setBlockAndUpdate(pos.west(), BeachShell.CORAL.get().defaultBlockState());
            helper.assertTrue(!BeachShell.canWashUp(level, pos), "Beach finds ignored nearby coral");
            level.removeBlock(pos.west().below(), false);
            level.setBlockAndUpdate(pos, BeachShell.BLOCK.get().defaultBlockState());
            helper.assertTrue(!BeachShell.reveal(level, pos), "A guest spawned before shell removal");
            level.removeBlock(pos, false);
            spawning.set(false, level.getServer());
            helper.assertTrue(!BeachShell.reveal(level, pos), "Shell ignored disabled mob spawning");
            spawning.set(true, level.getServer());
            helper.assertTrue(BeachShell.reveal(level, pos), "Eligible shore did not release a guest");
            var guests = level.getEntitiesOfClass(ShoreCrab.class, new AABB(pos));
            helper.assertTrue(guests.size() == 1, "One inhabited shell must release one guest");
            var guest = guests.getFirst();
            var species = guest.species();
            helper.assertTrue(species.canSpawn(level, pos)
                    && (species.id.endsWith("_crab") || species.id.endsWith("_shrimp") || species.id.endsWith("_prawn"))
                    && guest.position().distanceToSqr(Vec3.atBottomCenterOf(pos)) < .001
                    && guest.getDeltaMovement().y > 0, "Guest species, location or emergence motion is wrong");
        } finally {
            spawning.set(previous, level.getServer());
            level.getEntitiesOfClass(ShoreCrab.class, new AABB(pos)).forEach(ShoreCrab::discard);
            for (var cell : List.of(water, water.below(), pos, pos.below(), pos.below(2),
                    pos.west(), pos.west().below()))
                level.removeBlock(cell, false);
        }
        helper.succeed();
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void shellPickupSettlesOnlyOnce(GameTestHelper helper) {
        var level = helper.getLevel();
        var pos = helper.absolutePos(BlockPos.ZERO).atY(314);
        var player = CreatureGameTests.mockPlayer(helper);
        try {
            level.setBlockAndUpdate(pos.below(), Blocks.SANDSTONE.defaultBlockState());
            var shell = BeachShell.BLOCK.get().defaultBlockState().setValue(BeachShell.SPIRAL, true)
                    .setValue(BeachShell.REVERSED, true);
            level.setBlockAndUpdate(pos, shell);
            player.setPos(Vec3.atBottomCenterOf(pos.west()));
            long before = count(player, "shell_fragments");
            helper.assertTrue(pos.equals(WeedPatch.nearest(player)), "F did not target the nearby shell");
            WeedPatch.pickUp(player);
            WeedPatch.pickUp(player);
            helper.assertTrue(level.isEmptyBlock(pos) && ParcelActions.busy(player),
                    "Pickup did not remove the shell and start its animation");
            ParcelActions.clear(player);
            WeedPatch.pickUp(player);
            var lifts = level.getEntitiesOfClass(WeedLift.class, new AABB(pos));
            helper.assertTrue(count(player, "shell_fragments") == before + 1 && lifts.size() == 1,
                    "Repeated F awarded duplicate shell fragments or spawned duplicate pickup animations");
            var lift = lifts.getFirst();
            helper.assertTrue(lift.shell() && lift.state() == shell,
                    "Pickup animation lost the spiral shell variant or orientation");
        } finally {
            ParcelActions.clear(player);
            level.getEntitiesOfClass(WeedLift.class, new AABB(pos)).forEach(WeedLift::discard);
            level.removeBlock(pos, false);
            level.removeBlock(pos.below(), false);
            level.getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void driftingStarGoesIntoBackpackOnce(GameTestHelper helper) {
        var level = helper.getLevel();
        var pos = helper.absolutePos(BlockPos.ZERO).atY(313);
        var player = CreatureGameTests.mockPlayer(helper);
        try {
            var star = BeachShell.DRIFTING_STAR.get().defaultBlockState();
            level.setBlockAndUpdate(pos.below(), Blocks.SAND.defaultBlockState());
            level.setBlockAndUpdate(pos, star);
            helper.assertTrue(level.getBlockEntity(pos) instanceof DriftingStar.Anchor &&
                    star.getLightEmission(level, pos) == 11, "Missing animated luminous star");
            player.setPos(Vec3.atBottomCenterOf(pos.west()));
            long before = count(player, "drifting_star");
            helper.assertTrue(star.getCollisionShape(level, pos).isEmpty() && pos.equals(WeedPatch.nearest(player)),
                    "Beach star blocked movement or could not be picked up");
            WeedPatch.pickUp(player);
            ParcelActions.clear(player);
            WeedPatch.pickUp(player);
            helper.assertTrue(level.isEmptyBlock(pos) && count(player, "drifting_star") == before + 1
                    && count(player, "flying_star") == 0, "Beach star awarded the wrong item or repeated");
            for (var entry : Xbgd.backpack(player).entries()) {
                if (!entry.stack().is(Xbgd.DRIFTING_STAR.get())) continue;
                var reward = StarRewards.contents(entry.stack());
                helper.assertTrue(!reward.isEmpty() && ItemStack.matches(reward,
                        StarRewards.preview(Xbgd.backpack(player), entry.slot())), "Beach reward not sealed on pickup");
            }
            var lifts = level.getEntitiesOfClass(WeedLift.class, new AABB(pos));
            helper.assertTrue(lifts.size() == 1 && !lifts.getFirst().shell() && lifts.getFirst().state() == star,
                    "Beach star did not retain its model on pickup");
        } finally {
            ParcelActions.clear(player);
            level.getEntitiesOfClass(WeedLift.class, new AABB(pos)).forEach(WeedLift::discard);
            level.removeBlock(pos, false);
            level.removeBlock(pos.below(), false);
            level.getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void coralWashesUpAndLiftsWithoutAShellGuest(GameTestHelper helper) {
        var level = helper.getLevel();
        var pos = helper.absolutePos(BlockPos.ZERO).atY(313);
        var player = CreatureGameTests.mockPlayer(helper);
        try {
            var random = RandomSource.create(51794);
            var variants = new java.util.HashSet<net.minecraft.world.level.block.state.BlockState>();
            for (int i = 0; i < 100; i++) variants.add(BeachShell.washedUp(random));
            helper.assertTrue(variants.size() == 8, "Missing a beach find variant or orientation");
            var coral = BeachShell.CORAL.get().defaultBlockState().setValue(BeachFind.REVERSED, true);
            level.setBlockAndUpdate(pos.below(), Blocks.SANDSTONE.defaultBlockState());
            level.setBlockAndUpdate(pos, coral);
            level.removeBlock(pos.below(), false);
            helper.assertTrue(variants.contains(coral) && level.isEmptyBlock(pos)
                    && coral.getCollisionShape(level, pos).isEmpty(), "Floating or collidable beach coral");
            level.setBlockAndUpdate(pos.below(), Blocks.SANDSTONE.defaultBlockState());
            level.setBlockAndUpdate(pos, coral);
            player.setPos(Vec3.atBottomCenterOf(pos.west()));
            long branches = count(player, "coral_branch"), fragments = count(player, "shell_fragments");
            helper.assertTrue(pos.equals(WeedPatch.nearest(player)), "F missed the coral branch");
            WeedPatch.pickUp(player);
            ParcelActions.clear(player);
            WeedPatch.pickUp(player);
            var lifts = level.getEntitiesOfClass(WeedLift.class, new AABB(pos));
            helper.assertTrue(level.isEmptyBlock(pos) && count(player, "coral_branch") == branches + 1
                    && count(player, "shell_fragments") == fragments && lifts.size() == 1,
                    "Coral pickup gave the wrong item or repeated its award");
            var lift = lifts.getFirst();
            helper.assertTrue(lift.beachFind() && !lift.shell() && lift.state() == coral,
                    "Coral pickup entered the shell guest path or lost its orientation");
        } finally {
            ParcelActions.clear(player);
            level.getEntitiesOfClass(WeedLift.class, new AABB(pos)).forEach(WeedLift::discard);
            level.removeBlock(pos, false);
            level.removeBlock(pos.below(), false);
            level.getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    private static long count(ServerPlayer player, String id) {
        long count = 0;
        var item = BuiltInRegistries.ITEM.get(Xbgd.id(id));
        for (var entry : Xbgd.backpack(player).entries())
            if (entry.stack().is(item)) count += entry.count();
        return count;
    }
}
