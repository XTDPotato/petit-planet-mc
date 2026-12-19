package xbgd;

import java.util.List;
import java.util.function.IntConsumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(Xbgd.ID)
@PrefixGameTestTemplate(false)
public final class PickMiningGameTests {
    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void heldAirSwingIsFreeAndDoesNotRepeat(GameTestHelper helper) {
        var rig = prepare(helper, 215, 2, false);
        helper.assertTrue(PickMining.AIR_DURATION == 23, "挥空动画时长应为 23 刻");
        PickMining.input(rig.player, 1);
        rig.check(0, 2, 0, true);
        rig.run(PickMining.AIR_DURATION * 2, tick -> {
            rig.holdAndTick(tick);
            rig.check(0, 2, 0, tick < PickMining.AIR_DURATION);
            helper.assertTrue(!Exhaustion.active(rig.player), "挥空误触发饿肚子动画");
        });
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void wallReboundLocksBothHeightTiersWithoutSpendingStrength(GameTestHelper helper) {
        var rig = prepare(helper, 218, 2, false);
        var player = rig.player;
        var level = helper.getLevel();
        var block = Blocks.OAK_LOG.defaultBlockState();
        player.setXRot(0);
        helper.assertTrue(PickMining.reboundHit(player) == null, "The floor must not count as a wall");
        level.setBlockAndUpdate(rig.pos.above(), block);
        helper.assertTrue(rig.pos.above().equals(PickMining.reboundHit(player).getBlockPos()), "Upper wall cell was ignored");
        level.removeBlock(rig.pos.above(), false);
        level.setBlockAndUpdate(rig.pos, block);
        helper.assertTrue(rig.pos.equals(PickMining.reboundHit(player).getBlockPos()), "Lower wall cell was ignored");
        player.setXRot(65);
        helper.assertTrue(PickMining.reboundHit(player) == null, "A downward swing targeted the wall");
        player.setXRot(0);
        PickMining.input(player, 1);
        var speed = net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED;
        var jump = net.minecraft.world.entity.ai.attributes.Attributes.JUMP_STRENGTH;
        helper.assertTrue(PickMining.rebounding(player) && player.getAttributeValue(speed) == 0
                && player.getAttributeValue(jump) == 0, "Rebound did not lock movement and jumping");
        rig.run(PickMining.REBOUND_DURATION + 8, tick -> {
            if (tick < PickMining.REBOUND_DURATION) PickMining.input(player, 1);
            rig.holdAndTick(tick);
            boolean locked = tick < PickMining.REBOUND_DURATION;
            rig.check(0, 2, 0, locked);
            helper.assertTrue(level.getBlockState(rig.pos) == block && PickMining.rebounding(player) == locked
                    && (player.getAttributeValue(speed) == 0) == locked && (player.getAttributeValue(jump) == 0) == locked,
                    "Rebound broke the block, chained on hold, or left the lock behind");
        });
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void reboundRespectsFrontReachAndObstructedOre(GameTestHelper helper) {
        var rig = prepare(helper, 219, 2, true);
        var player = rig.player;
        var level = helper.getLevel();
        var wall = Blocks.OAK_LOG.defaultBlockState();
        var near = rig.pos.north();
        var side = near.east();
        var far = rig.pos.south();
        level.setBlockAndUpdate(side, wall);
        level.setBlockAndUpdate(far, wall);
        helper.assertTrue(PickMining.reboundHit(player) == null && rig.pos.equals(PickMining.target(player)),
                "Walls off to the side or out of reach must not block mining");
        level.removeBlock(side, false);
        level.removeBlock(far, false);
        level.setBlockAndUpdate(near, wall);
        var hit = PickMining.reboundHit(player);
        helper.assertTrue(hit != null && hit.getBlockPos().equals(near) && hit.getLocation().z == near.getZ()
                && PickMining.target(player) == null, "The near wall should intercept the swing at its front face");
        PickMining.input(player, 1);
        helper.assertTrue(PickMining.rebounding(player) && !BackpackTools.canSwitch(player),
                "An obstructed ore must rebound and lock tool switching");
        rig.run(PickMining.REBOUND_DURATION, tick -> {
            rig.holdAndTick(tick);
            rig.check(5, 2, 0, tick < PickMining.REBOUND_DURATION);
            if (tick == PickMining.REBOUND_DURATION) level.removeBlock(near, false);
        });
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void zeroStrengthBlocksPickWithOrWithoutOre(GameTestHelper helper) {
        var rig = prepare(helper, 220, 0, false);
        var player = rig.player;
        helper.assertTrue(player.isCreative(), "必须覆盖创造模式零力气的限制");
        PickMining.input(player, 1);
        rig.check(0, 0, 0, false);
        long start = Exhaustion.startTick(player);
        helper.assertTrue(Exhaustion.active(player), "零力气挥空没有提示饥饿");
        rig.placeOre();
        rig.run(Exhaustion.DURATION_TICKS, tick -> {
            player.setOnGround(true);
            PickMining.input(player, 1);
            PickMining.tick(player);
            rig.check(5, 0, 0, false);
            long expectedStart = tick < Exhaustion.DURATION_TICKS ? start : start + tick;
            helper.assertTrue(Exhaustion.active(player) && Exhaustion.startTick(player) == expectedStart,
                    "饥饿期间连按不应打断动画，结束后对准矿物再按应重新提示");
        });
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void tapSpendsLastPointOnlyAtImpact(GameTestHelper helper) {
        var rig = prepare(helper, 225, 1, true);
        helper.assertTrue(PickMining.IMPACT == 8 && PickMining.DURATION == 20, "命中应在第 8 刻，收势应在第 20 刻结束");
        PickMining.input(rig.player, 1);
        PickMining.input(rig.player, 0);
        rig.check(5, 1, 0, true);
        rig.run(PickMining.DURATION + 1, tick -> {
            PickMining.tick(rig.player);
            if (tick == PickMining.IMPACT) PickMining.tick(rig.player);
            int hits = tick < PickMining.IMPACT ? 0 : 1;
            rig.check(5 - hits, 1 - hits, hits, tick < PickMining.DURATION);
        });
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void heldPickStopsAfterTwoPaidHits(GameTestHelper helper) {
        var rig = prepare(helper, 230, 2, true);
        PickMining.input(rig.player, 1);
        rig.run(3 * PickMining.DURATION, tick -> {
            rig.holdAndTick(tick);
            int hits = tick < PickMining.IMPACT ? 0 : tick < PickMining.DURATION + PickMining.IMPACT ? 1 : 2;
            rig.check(5 - hits, 2 - hits, hits, tick < 2 * PickMining.DURATION);
        });
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void missingTargetCostsNothing(GameTestHelper helper) {
        var rig = prepare(helper, 235, 2, true);
        PickMining.input(rig.player, 1);
        rig.check(5, 2, 0, true);
        rig.run(2 * PickMining.DURATION, tick -> {
            if (tick == PickMining.IMPACT - 1) helper.getLevel().removeBlock(rig.pos, false);
            rig.holdAndTick(tick);
            rig.check(tick < PickMining.IMPACT - 1 ? 5 : 0, 2, 0, tick < PickMining.DURATION);
        });
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void mealBonusVeinDropsAllUnitsInOneSwing(GameTestHelper helper) {
        var rig = prepare(helper, 230, 2, true);
        var bonus = MealBonus.of("dish_recipe_80");
        MealBonuses.apply(rig.player, bonus, false);
        PickMining.input(rig.player, 1);
        rig.run(PickMining.DURATION, tick -> {
            PickMining.tick(rig.player);
            boolean struck = tick >= PickMining.IMPACT;
            rig.check(struck ? 0 : 5, struck ? 1 : 2, struck ? 5 : 0, tick < PickMining.DURATION);
            if (tick == PickMining.DURATION) {
                for (int i = 1; i < bonus.amount(); i++) MealBonuses.spend(rig.player, MealBonus.Kind.BREAK);
                helper.assertTrue(MealBonuses.tier(rig.player, MealBonus.Kind.BREAK) == 0,
                        "The boosted strike should spend exactly one charge");
            }
        });
    }

    private static Rig prepare(GameTestHelper helper, int height, int strength, boolean ore) {
        var level = helper.getLevel();
        var pos = helper.absolutePos(BlockPos.ZERO).atY(height);
        var player = CreatureGameTests.mockPlayer(helper);
        var rig = new Rig(helper, player, pos);
        for (var cell : rig.floor()) level.setBlockAndUpdate(cell, Blocks.STONE.defaultBlockState());
        player.setNoGravity(true);
        player.setPos(Vec3.atBottomCenterOf(pos.north(2)));
        player.setYRot(0);
        player.setXRot((float) Math.toDegrees(Math.atan2(player.getEyeY() - height - .2, 2)));
        player.setOnGround(true);
        var meals = new MealState();
        meals.changeStrength(strength);
        Xbgd.store(player, meals, List.of(Xbgd.PICK.get().getDefaultInstance()));
        for (var entry : Xbgd.backpack(player).entries())
            if (entry.stack().is(Xbgd.PICK.get())) Showcase.start(player, entry.slot());
        helper.assertTrue(Showcase.holdingPick(player) && PickMining.target(player) == null, "斧镐未装备或场地有残留矿物");
        if (ore) rig.placeOre();
        return rig;
    }

    private record Rig(GameTestHelper helper, ServerPlayer player, BlockPos pos) {
        Iterable<BlockPos> floor() {
            return BlockPos.betweenClosed(pos.offset(-1, -1, -2), pos.offset(1, -1, 1));
        }

        void placeOre() {
            helper.getLevel().setBlockAndUpdate(pos, SurfaceOre.QUARTZ.get().defaultBlockState());
            helper.assertTrue(pos.equals(PickMining.target(player)), "测试视线未命中矿堆");
        }

        void holdAndTick(int tick) {
            if (tick % PickMining.HOLD_REFRESH == 0) PickMining.input(player, 2);
            PickMining.tick(player);
        }

        void check(int units, int strength, int count, boolean busy) {
            int remaining = helper.getLevel().getBlockState(pos).getOptionalValue(SurfaceOre.REMAINING).orElse(0);
            var drops = helper.getLevel().getEntitiesOfClass(GroundParcel.class, new AABB(pos).inflate(1, .3, 1),
                    GroundParcel::mined);
            helper.assertTrue(remaining == units && Xbgd.state(player).strength() == strength
                    && drops.size() == count && drops.stream().allMatch(p -> p.count() == 1)
                    && PickMining.busy(player) == busy, "矿量/力气/掉落/动作不符，实际为 " + remaining + "/"
                    + Xbgd.state(player).strength() + "/" + drops.size() + "/" + PickMining.busy(player)
                    + "，预期为 " + units + "/" + strength + "/" + count + "/" + busy);
        }

        void run(int duration, IntConsumer step) {
            // The embedded mock has no connected client to drive its player tick and hold refreshes.
            for (int i = 1; i <= duration; i++) {
                int tick = i;
                helper.runAfterDelay(tick, () -> {
                    step.accept(tick);
                    if (tick == duration) {
                        BackpackTools.reset(player);
                        Exhaustion.clear(player);
                        var level = helper.getLevel();
                        level.getEntitiesOfClass(GroundParcel.class, new AABB(pos).inflate(1), GroundParcel::mined)
                                .forEach(GroundParcel::discard);
                        level.removeBlock(pos, false);
                        for (var cell : floor()) level.removeBlock(cell, false);
                        level.getServer().getPlayerList().remove(player);
                        helper.succeed();
                    }
                });
            }
        }
    }
}
