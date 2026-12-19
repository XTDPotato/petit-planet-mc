package xbgd;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(Xbgd.ID)
@PrefixGameTestTemplate(false)
public final class OrchardTests {
    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void choppingGivesFiveDesignCardsPerHundredRolls(GameTestHelper helper) {
        var level = helper.getLevel();
        var pos = helper.absolutePos(BlockPos.ZERO).atY(253);
        for (var p : BlockPos.betweenClosed(pos.offset(-1,-1,-1),pos.offset(1,-1,1)))
            level.setBlockAndUpdate(p, Blocks.GRASS_BLOCK.defaultBlockState());
        var area = new net.minecraft.world.phys.AABB(pos).inflate(1);
        for (int roll = 0; roll < 100; roll++) {
            TreeFelling.dropIdeaCard(level, pos, roll);
            var drops = level.getEntitiesOfClass(GroundParcel.class, area);
            helper.assertTrue(drops.size() == (roll < 5 ? 1 : 0), "Incorrect design drop at roll " + roll);
            for (var drop : drops) {
                helper.assertTrue(drop.count() == 1 && drop.mined() && GroundParcel.loose(drop.display())
                        && Furniture.card(drop.display()) != null, "Expected a loose card with a furniture recipe");
                drop.discard();
            }
        }
        helper.succeed();
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void orchardCatalogAndStages(GameTestHelper helper) {
        var level = helper.getLevel();
        var pos = helper.absolutePos(new BlockPos(3, 2, 3)).atY(210);
        level.setBlockAndUpdate(pos.below(), Blocks.GRASS_BLOCK.defaultBlockState());
        long day = OrchardTree.today();
        helper.assertTrue(OrchardTree.TREES.size() == 13, "Incomplete tree catalog");
        for (var kind : OrchardTree.Species.values()) {
            var tree = OrchardTree.TREES.get(kind.id).get();
            var seed = BuiltInRegistries.ITEM.get(Xbgd.id(kind.id));
            helper.assertTrue(seed instanceof BlockItem b && b.getBlock() == tree
                    && PrecisionPlanting.seed(seed.getDefaultInstance()), "Tree not plantable: " + kind);
            for (int roll = 0; roll < 100; roll++)
                helper.assertTrue(BuiltInRegistries.ITEM.containsKey(Xbgd.id(kind.material(roll))), "Missing tree material");
            int expected = kind.fruit == null ? 0 : 2;
            helper.assertTrue(kind.stems().size() == expected, "Unexpected fruit count on " + kind);
            for (int gap = 1; gap <= 3; gap++) {
                var adult = tree.defaultBlockState().setValue(OrchardTree.STAGE, 2).setValue(OrchardTree.FRUIT_GAP, gap);
                int left = expected;
                for (int hit=1; hit<=3; hit++) {
                    if (kind.fruit != null && hit != gap) left--;
                    helper.assertTrue(OrchardTree.fruitCount(adult.setValue(OrchardTree.CUTS,hit)) == left,
                            "Fruit schedule mismatch " + kind);
                }
            }
            if (kind.fruit != null) helper.assertTrue(BuiltInRegistries.ITEM.containsKey(Xbgd.id(kind.fruit)),
                    "Missing fruit " + kind);
            level.setBlockAndUpdate(pos, tree.defaultBlockState());
            var root = (OrchardTree.Root)level.getBlockEntity(pos);
            helper.assertTrue(!OrchardTree.available(root.getBlockState()), "Seedling accepted a chop");
            root.refresh(level, root.getBlockState(), day + 1);
            helper.assertTrue(root.getBlockState().getValue(OrchardTree.STAGE) == 1
                    && !OrchardTree.available(root.getBlockState()), "Young tree accepted a chop");
            root.refresh(level, root.getBlockState(), day + 2);
            helper.assertTrue(OrchardTree.available(root.getBlockState()), "Missing mature tree " + kind);
            level.removeBlock(pos, false);
        }
        helper.succeed();
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void orchardThreeChopsAndDailyReset(GameTestHelper helper) {
        var level = helper.getLevel();
        var pos = helper.absolutePos(new BlockPos(3, 2, 3)).atY(218);
        var player = CreatureGameTests.mockPlayer(helper);
        try {
            player.setPos(pos.getX() + .5, pos.getY(), pos.getZ() - 1);
            player.setYRot(0);
            player.setXRot(0);
            for (var soil : BlockPos.betweenClosed(pos.offset(-1,-1,-1),pos.offset(1,-1,1)))
                level.setBlockAndUpdate(soil, Blocks.GRASS_BLOCK.defaultBlockState());
            var tree = OrchardTree.TREES.get("plant_88").get();
            var state = tree.defaultBlockState().setValue(OrchardTree.STAGE, 2);
            level.setBlockAndUpdate(pos, state);
            for (int i=1; i<=3; i++) {
                helper.assertTrue(pos.equals(PickMining.target(player)), "Missed trunk above root cell");
                helper.assertTrue(tree.chop(player,pos,level.getBlockState(pos)), "Chop failed");
                helper.assertTrue(level.getBlockState(pos).getValue(OrchardTree.CUTS)==i, "Wrong scar count");
                int remaining = OrchardTree.fruitCount(level.getBlockState(pos));
                var materials = level.getEntitiesOfClass(GroundParcel.class, new net.minecraft.world.phys.AABB(pos).inflate(2),
                        d -> OrchardTree.isTimber(d.display()));
                helper.assertTrue(materials.size() == i && materials.stream().allMatch(d -> d.count() == 1),
                        "Expected exactly one material per hit");
                var apples = level.getEntitiesOfClass(GroundParcel.class, new net.minecraft.world.phys.AABB(pos).inflate(2),
                        d -> OrchardTree.fruitKind(d.display()) == tree.species);
                helper.assertTrue(apples.size() + remaining == 2 && (i < 3 || apples.size() == 2),
                        "Missing or repeated fruit drop");
            }
            helper.assertTrue(!tree.chop(player,pos,level.getBlockState(pos)) && PickMining.target(player)==null,
                    "Fourth hit should not drop anything");
            var drops = level.getEntitiesOfClass(GroundParcel.class, new net.minecraft.world.phys.AABB(pos).inflate(2));
            helper.assertTrue(drops.stream().filter(d -> OrchardTree.isTimber(d.display())).count()==3,
                    "Expected one material per hit");
            var root = (OrchardTree.Root)level.getBlockEntity(pos);
            var tag = root.saveWithoutMetadata(level.registryAccess());
            var saved = root.getBlockState();
            level.removeBlock(pos, false);
            level.setBlockAndUpdate(pos, saved);
            root = (OrchardTree.Root)level.getBlockEntity(pos);
            root.loadWithComponents(tag,level.registryAccess());
            root.refresh(level,saved,OrchardTree.today());
            helper.assertTrue(!OrchardTree.available(root.getBlockState()), "Reload reset the tree");
            root.refresh(level,saved,OrchardTree.today()+1);
            helper.assertTrue(OrchardTree.available(root.getBlockState())
                    && OrchardTree.fruitCount(root.getBlockState()) == 2, "Midnight did not restore three chops");
            drops.forEach(GroundParcel::discard);
        } finally {
            level.getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void weedAndTreeRewardOdds(GameTestHelper helper) {
        var level = helper.getLevel();
        var pos = helper.absolutePos(new BlockPos(3,2,3)).atY(224);
        level.setBlockAndUpdate(pos.below(), Blocks.GRASS_BLOCK.defaultBlockState());
        int count = 0;
        for (int roll=0; roll<10; roll++) {
            var ant = WeedPatch.revealAnt(level, pos, roll);
            if (ant == null) continue;
            count++;
            helper.assertTrue(ant.position().equals(net.minecraft.world.phys.Vec3.atBottomCenterOf(pos))
                    && "5".equals(ShoreSpecies.of(ant.getType()).landGroup()), "Wrong ant species or spawn cell");
            ant.discard();
        }
        helper.assertTrue(count == 1, "Expected one ant outcome in ten");
        int payouts = 0;
        for (int roll=0; roll<OrchardTree.COIN_ROLLS; roll++) {
            int amount = OrchardTree.bonusCoins(roll);
            if (amount == 0) continue;
            helper.assertTrue(amount == 15, "A bonus must contain exactly 15 Luca");
            payouts++;
        }
        helper.assertTrue(payouts * 20 == OrchardTree.COIN_ROLLS, "Expected a 5% bonus chance");
        helper.succeed();
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void orchardProduceUsesBackpackItems(GameTestHelper helper) {
        var level = helper.getLevel();
        var player = CreatureGameTests.mockPlayer(helper);
        var center = helper.absolutePos(new BlockPos(3,2,3)).atY(232);
        var kinds = java.util.List.of(OrchardTree.Species.BAMBOO, OrchardTree.Species.CACTUS, OrchardTree.Species.AVOCADO);
        var expected = java.util.List.of("bamboo_shoot", "cactus_fruit", "avocado");
        try {
            for (int index = 0; index < kinds.size(); index++) {
                var kind = kinds.get(index);
                var pos = center.above(index * 6);
                var tree = OrchardTree.TREES.get(kind.id).get();
                var produce = BuiltInRegistries.ITEM.get(Xbgd.id(expected.get(index)));
                helper.assertTrue(kind.produce().is(produce) && GroundParcel.loose(kind.produce()), "Incorrect model " + kind);
                for (var point : kind.stems()) {
                    helper.assertTrue(kind == OrchardTree.Species.BAMBOO ? point.y == 0 : point.y > 1,
                            "Wrong produce height " + kind);
                }
                for (var soil : BlockPos.betweenClosed(pos.offset(-1,-1,-1),pos.offset(1,-1,1)))
                    level.setBlockAndUpdate(soil, Blocks.GRASS_BLOCK.defaultBlockState());
                player.setPos(pos.getX()+.5, pos.getY(), pos.getZ()-1);
                level.setBlockAndUpdate(pos,tree.defaultBlockState().setValue(OrchardTree.STAGE,2));
                var bounds = new net.minecraft.world.phys.AABB(pos).inflate(2);
                for (int i=1; i<=3; i++) {
                    helper.assertTrue(tree.chop(player,pos,level.getBlockState(pos)), "Chop failed " + kind);
                    var drops = level.getEntitiesOfClass(GroundParcel.class,bounds, d -> d.display().is(produce));
                    helper.assertTrue(drops.size() + OrchardTree.fruitCount(level.getBlockState(pos)) == 2,
                            "Produce count changed " + kind);
                    for (var drop : drops) {
                        var origin = drop.position().add(drop.minedOffset(0));
                        helper.assertTrue(kind.stems().stream().anyMatch(p ->
                                p.add(net.minecraft.world.phys.Vec3.atBottomCenterOf(pos)).distanceToSqr(origin) < .0001),
                                "Drop did not start on the plant " + kind);
                    }
                }
                var all = level.getEntitiesOfClass(GroundParcel.class,bounds);
                helper.assertTrue(all.stream().filter(d -> d.display().is(produce)).count() == 2, "Wrong crop " + kind);
                all.forEach(GroundParcel::discard);
                level.removeBlock(pos,false);
            }
        } finally {
            level.getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void snowOnlyOnWinterLeaves(GameTestHelper helper) {
        long day = 24_000L;
        for (var kind : OrchardTree.Species.values()) {
            for (int i = 0; i < 224; i++) {
                boolean expected = kind != OrchardTree.Species.CACTUS && i % 112 >= 84;
                helper.assertTrue(kind.snowyLeaves(WorldSeason.at(i * day)) == expected
                        && kind.snowyLeaves(WorldSeason.at((i + 1) * day - 1)) == expected,
                        "Incorrect snow on " + kind + " at day " + i);
            }
        }
        helper.succeed();
    }
}
