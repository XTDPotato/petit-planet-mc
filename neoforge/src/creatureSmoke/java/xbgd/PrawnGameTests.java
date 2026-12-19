package xbgd;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(Xbgd.ID)
@PrefixGameTestTemplate(false)
public final class PrawnGameTests {
    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty", timeoutTicks = 2500)
    public static void tigerPrawnDigsAndReturnsAfterTwoMinutes(GameTestHelper helper) {
        var world = helper.getLevel();
        var floor = helper.absolutePos(BlockPos.ZERO).atY(305);
        for (var pos : BlockPos.betweenClosed(floor.offset(-6, 0, -4), floor.offset(10, 0, 4)))
            world.setBlockAndUpdate(pos, Blocks.SANDSTONE.defaultBlockState());
        var start = Vec3.atBottomCenterOf(floor.above());
        var home = start.add(0, 0, 3);
        var player = CreatureGameTests.mockPlayer(helper);
        player.setNoGravity(true);
        player.setPos(start.add(-3.3, 0, 0));
        player.setYRot(-90);
        ShoreApproach.sample(player);
        var prawn = ShoreSpecies.byId("shore_tiger_prawn").entity.get().create(world);
        prawn.setPos(start);
        prawn.setBurrowHome(null, home);
        world.addFreshEntity(prawn);
        var id = prawn.getUUID();
        int size = prawn.sizeCm100();
        int hiddenUntil = PrawnBurrow.DIG_TICKS + PrawnBurrow.HIDDEN_TICKS;
        helper.onEachTick(new Runnable() {
            private boolean sawFlee;
            private boolean sawDig;
            private boolean checkedWait;
            private boolean sawEmerge;

            @Override public void run() {
                float age = prawn.burrowAge(0);
                float emerge = prawn.emergeAge(0);
                if (helper.getTick() == 2490)
                    helper.fail("Prawn did not finish returning: dig=" + age + " emerge=" + emerge);
                if (!sawDig && age < 0) {
                    helper.assertTrue(helper.getTick() < 65, "Approaching the prawn never caused a burrow");
                    sawFlee |= prawn.isFleeing();
                    if (!sawFlee) {
                        var step = prawn.position().subtract(player.position()).multiply(1, 0, 1).normalize().scale(.14);
                        player.setPos(player.position().add(step));
                    }
                }
                ShoreApproach.sample(player);
                if (age >= 0) {
                    helper.assertTrue(world.getEntity(id) == prawn && !prawn.isPickable(),
                            "Burrowing removed the prawn or left it interactable");
                    if (!sawDig) {
                        helper.assertTrue(sawFlee && !prawn.isBurrowed(), "Prawn skipped retreat or the digging animation");
                        sawDig = true;
                    }
                    if (prawn.isBurrowed()) {
                        if (age == PrawnBurrow.DIG_TICKS) {
                            player.setPos(prawn.position().add(-1.1, 0, 0));
                            helper.assertTrue(!ShoreCapture.reachable(player, prawn), "Hidden prawn was a tongs target");
                            var tag = new CompoundTag();
                            prawn.addAdditionalSaveData(tag);
                            helper.assertTrue(tag.contains("xbgd_burrow") && tag.contains("xbgd_burrow_home"),
                                    "Burrow deadline or home was not saved");
                        }
                        checkedWait |= age == hiddenUntil - 1;
                    }
                } else if (emerge >= 0) {
                    helper.assertTrue(checkedWait && prawn.position().distanceToSqr(home) < .01 && !prawn.isPickable(),
                            "Prawn emerged too early, at the wrong place, or was prematurely interactable");
                    sawEmerge = true;
                } else if (sawEmerge) {
                    helper.assertTrue(prawn.isPickable() && prawn.sizeCm100() == size && world.getEntity(id) == prawn,
                            "Prawn did not finish emerging as the same specimen");
                    prawn.discard();
                    world.getServer().getPlayerList().remove(player);
                    helper.succeed();
                }
            }
        });
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void prawnBurrowScopeAndClips(GameTestHelper helper) {
        helper.assertTrue(PrawnBurrow.applies(ShoreSpecies.byId("shore_banded_coral_shrimp").motion)
                        && PrawnBurrow.applies(ShoreSpecies.byId("shore_hingebeak_shrimp").motion)
                        && !PrawnBurrow.applies(ShoreSpecies.byId("shore_true_lobster").motion)
                        && !PrawnBurrow.applies(ShoreSpecies.byId("shore_mantis_shrimp").motion),
                "Burrow escaped its modeled prawn and shrimp group");
        helper.assertTrue(CreatureClips.rotation(PrawnBurrow.DIG, "body", .74f, 0) < -30
                        && CreatureClips.position(PrawnBurrow.DIG, "body", 1, 1) < -6
                        && CreatureClips.position(PrawnBurrow.EMERGE, "body", 0, 1) < -6
                        && CreatureClips.rotation(PrawnBurrow.EMERGE, "body", 1, 0) == 0,
                "Burrow clips do not dive downward and settle at the surface");
        helper.succeed();
    }
}
