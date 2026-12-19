package xbgd;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(Xbgd.ID)
@PrefixGameTestTemplate(false)
public final class UrchinGameTests {
    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty", batch = "urchin_roll", timeoutTicks = 105)
    public static void emptyClampStartsSlowRoll(GameTestHelper helper) {
        var world = helper.getLevel();
        // Keep the whole chase in the ticking test chunk, including the forward roll.
        var origin = helper.absolutePos(BlockPos.ZERO);
        var ground = new BlockPos((origin.getX() & ~15) + 6, 257, (origin.getZ() & ~15) + 8);
        for (var pos : BlockPos.betweenClosed(ground.offset(-4, 0, -3), ground.offset(8, 0, 3)))
            world.setBlockAndUpdate(pos, Blocks.STONE.defaultBlockState());
        var base = Vec3.atBottomCenterOf(ground.above());
        var player = CreatureGameTests.mockPlayer(helper);
        var backpack = Xbgd.backpack(player);
        backpack.add(Xbgd.TONGS.get().getDefaultInstance());
        Xbgd.saveBackpack(player, backpack);
        BackpackTools.equip(player, backpack.entries().iterator().next().slot());
        var meals = Xbgd.state(player);
        meals.restore(100);
        Xbgd.commit(player, meals);
        player.setNoGravity(true);
        player.setPos(base);
        player.setYRot(-90);
        var front = urchin(world, base.add(2.7, 0, 0));
        var behind = urchin(world, base.add(-1.6, 0, 0));
        var shielded = urchin(world, base.add(1.9, 0, 1.5));
        var wall = ground.offset(1, 1, 1);
        world.setBlockAndUpdate(wall, Blocks.STONE.defaultBlockState());
        world.setBlockAndUpdate(wall.above(), Blocks.STONE.defaultBlockState());
        ShoreCapture.input(player, MealNetwork.Action.READY, 0);
        ShoreCapture.input(player, MealNetwork.Action.RELEASE, -1);
        helper.assertTrue(ShoreCapture.motion(player) != null && ShoreCapture.motion(player).released(),
                "The fixture did not release its equipped tongs");
        helper.onEachTick(() -> ShoreCapture.tick(player));
        final long closeAt = TongsMotion.READY_TICKS + TongsMotion.CLOSE_TICKS;
        helper.runAfterDelay(closeAt - 1, () -> {
            helper.assertTrue(front.urchinRollAge(0) < 0, "Urchin reacted before the jaws closed");
        });
        helper.runAfterDelay(closeAt + 7, () -> {
            helper.assertTrue(front.urchinRollAge(0) >= 0,
                    "A nearby empty clamp did not start the urchin roll");
            helper.assertTrue(behind.urchinRollAge(0) < 0 && shielded.urchinRollAge(0) < 0,
                    "An empty clamp startled an urchin behind the player or a wall");
        });
        helper.runAfterDelay(closeAt + 39, () -> {
            double moved = front.getX() - base.x - 2.7;
            helper.assertTrue(moved > .4 && moved < 1.65 && front.urchinRollAge(0) >= 0,
                    "The urchin stopped too soon, rushed, or rolled toward the player");
            player.setPos(front.position().add(-1.25, 0, 0));
            helper.assertTrue(ShoreCapture.reachable(player, front),
                    "A rolling urchin could not be caught");
        });
        helper.runAfterDelay(closeAt + UrchinRoll.DURATION_TICKS + 10, () -> {
            helper.assertTrue(front.isAlive() && front.urchinRollAge(0) < 0 && front.getX() > base.x + 4,
                    "Urchin failed to finish its roll alive");
            front.discard();
            behind.discard();
            shielded.discard();
            ShoreCapture.clear(player);
            world.getServer().getPlayerList().remove(player);
            helper.succeed();
        });
    }

    private static ShoreCrab urchin(ServerLevel world, Vec3 position) {
        var urchin = ShoreSpecies.byId("shore_sea_urchin").entity.get().create(world);
        urchin.setPos(position);
        world.addFreshEntity(urchin);
        return urchin;
    }
}
