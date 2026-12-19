package xbgd;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(Xbgd.ID)
@PrefixGameTestTemplate(false)
public final class LobsterChargeGameTests {
    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty", batch = "lobster_contact")
    public static void exposedApproachCausesOneImpactAndDig(GameTestHelper helper) {
        encounter(helper, false);
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty", batch = "lobster_dodge")
    public static void dodgingTheChargeAvoidsKnockdown(GameTestHelper helper) {
        encounter(helper, true);
    }

    private static void encounter(GameTestHelper helper, boolean dodge) {
        var world = helper.getLevel();
        var chunk = new ChunkPos(helper.absolutePos(BlockPos.ZERO));
        var floor = new BlockPos(chunk.getBlockX(8), 247, chunk.getBlockZ(8));
        for (var cell : BlockPos.betweenClosed(floor.offset(-6, 0, -3), floor.offset(4, 0, 3)))
            world.setBlockAndUpdate(cell, Blocks.SANDSTONE.defaultBlockState());
        var start = Vec3.atBottomCenterOf(floor.above());
        var player = CreatureGameTests.mockPlayer(helper);
        player.setNoGravity(true);
        if (dodge) {
            var bag = Xbgd.backpack(player);
            bag.add(Xbgd.TONGS.get().getDefaultInstance());
            Xbgd.saveBackpack(player, bag);
            BackpackTools.equip(player, bag.entries().iterator().next().slot());
            var meals = Xbgd.state(player);
            meals.restore(10);
            Xbgd.commit(player, meals);
            ShoreCapture.input(player, MealNetwork.Action.READY, -1);
            helper.assertTrue(ShoreCapture.motion(player) != null && !ShoreCapture.startlesShoreLife(player),
                    "Held tongs did not conceal the approach");
        } else player.setShiftKeyDown(true);
        player.setPos(start.add(-3, 0, 0));
        player.setYRot(-90);
        ShoreApproach.sample(player);
        var lobster = ShoreSpecies.byId("shore_neptune_lobster").entity.get().create(world);
        lobster.setPos(start);
        world.addFreshEntity(lobster);
        helper.assertTrue(LobsterCharge.applies(lobster.species())
                        && !LobsterCharge.applies(ShoreSpecies.byId("shore_scalloped_spiny_lobster"))
                        && CreatureClips.rotation(LobsterCharge.CLIP, "claw_left_big", .28f, 0) > 30,
                "Wrong charge species or missing raised claws");
        helper.onEachTick(new Runnable() {
            private long hit = -1, dig = -1;
            private boolean launched, dodged;

            @Override public void run() {
                long tick = helper.getTick();
                float age = lobster.coastalGuardAge(0);
                if (tick == 85) helper.fail("Unfinished charge: age=" + age + ", hit=" + hit + ", dig=" + dig
                        + ", dodge=" + dodged + ", offset=" + lobster.position().subtract(start)
                        + ", action=" + lobster.coastalAction(0) + ", entity ticks=" + lobster.tickCount);
                if (tick < 18) {
                    helper.assertTrue(age < 0 && !ShoreKnockdown.active(player),
                            "A concealed player or one behind a wall triggered the charge");
                    if (tick == 9) {
                        player.setPos(start.add(-3, 0, 0));
                        player.setShiftKeyDown(false);
                        if (dodge) ShoreCapture.input(player, MealNetwork.Action.CANCEL, -1);
                        world.setBlockAndUpdate(floor.west().above(), Blocks.STONE.defaultBlockState());
                        world.setBlockAndUpdate(floor.west().above(2), Blocks.STONE.defaultBlockState());
                    }
                    player.setPos(player.position().add(.1, 0, 0));
                } else if (tick == 18) {
                    world.removeBlock(floor.west().above(), false);
                    world.removeBlock(floor.west().above(2), false);
                    player.setPos(start.add(-3, 0, 0));
                } else if (!launched && age < 0) {
                    helper.assertTrue(tick < 32, "Approach never triggered the charge");
                    player.setPos(player.position().add(.12, 0, 0));
                } else {
                    launched = true;
                    if (dodge && !dodged && lobster.getX() < start.x - .2) {
                        player.setPos(player.position().add(0, 0, 2));
                        dodged = true;
                    }
                    if (ShoreKnockdown.active(player) && hit < 0) {
                        helper.assertTrue(!dodge && age >= LobsterCharge.WARN
                                        && lobster.getBoundingBox().inflate(.1).intersects(player.getBoundingBox()),
                                "The rush knocked down a player before contact");
                        hit = tick;
                    }
                    if (lobster.burrowAge(0) >= 0 && dig < 0) {
                        helper.assertTrue((dodge ? dodged && hit < 0 : hit >= 0 && tick - hit >= LobsterCharge.RECOVER)
                                        && !lobster.isPickable(), "Incorrect contact or recovery before digging");
                        dig = tick;
                    }
                    if (lobster.isRemoved()) {
                        helper.assertTrue(dig >= 0 && tick - dig >= PrawnBurrow.DIG_TICKS
                                        && (dodge ? hit < 0 : ShoreKnockdown.active(player)),
                                "Lobster vanished early or did not finish its response");
                        world.getServer().getPlayerList().remove(player);
                        helper.succeed();
                    }
                }
                ShoreApproach.sample(player);
            }
        });
    }
}
