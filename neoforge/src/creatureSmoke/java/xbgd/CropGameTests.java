package xbgd;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.loot.LootParams;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(Xbgd.ID)
@PrefixGameTestTemplate(false)
public final class CropGameTests {
    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void villageShopAndFertilizer(GameTestHelper helper) {
        var level = helper.getLevel();
        var center = helper.absolutePos(new BlockPos(3, 2, 3)).atY(232);
        for (var pos : BlockPos.betweenClosed(center.offset(-3,-1,-1),center.offset(3,-1,2)))
            level.setBlockAndUpdate(pos, Blocks.GRASS_BLOCK.defaultBlockState());
        level.setBlockAndUpdate(center.above(), Blocks.BRICKS.defaultBlockState());
        helper.assertTrue(!VillageMarket.build(level,center) && level.isEmptyBlock(center.west(2)),
                "Market must not overwrite existing structures");
        level.removeBlock(center.above(),false);
        helper.assertTrue(VillageMarket.build(level,center) &&
                level.getBlockEntity(center.west(2)) instanceof MarketStand.Sign &&
                level.getBlockState(center.east()).is(FarmStation.SHOP.get()) &&
                level.getBlockEntity(center.east(2)) instanceof FarmStation.Drum,"Village market not functional");
        var ingredients = java.util.List.of(new FarmStation.Input(-2,"xbgd:plant_199",99,1),
                new FarmStation.Input(10001,"minecraft:oak_sapling",5,1),
                new FarmStation.Input(0,"xbgd:mushroom_soup",1,2));
        var batch=FarmStation.mix(ingredients,java.util.Map.of(-2,44,10001,5,0,1));
        helper.assertTrue(batch.minutes()==560 && java.util.Arrays.stream(batch.amounts()).sum()==35 &&
                java.util.Arrays.equals(batch.effects(),new int[]{52,30,30}),"Wrong recipe preview");
        for(var invalid:java.util.List.of(java.util.Map.of(-2,51),java.util.Map.of(-2,50,0,1),
                java.util.Map.of(-2,-1),java.util.Map.of(0,2),java.util.Map.of(1,1)))
            helper.assertTrue(FarmStation.mix(ingredients,invalid)==null,"Invalid input accepted");
        for(int n=1;n<=50;n++) {
            var single=FarmStation.mix(ingredients,java.util.Map.of(-2,n));
            helper.assertTrue(java.util.Arrays.stream(single.amounts()).sum()==(n*7+9)/10,"Rounding lost a bag");
        }
        helper.succeed();
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void wildGradesMatchAllCultivars(GameTestHelper helper) {
        int[] counts = new int[5];
        for (int i=0;i<100;i++) counts[WildCropFeature.grade(i)]++;
        helper.assertTrue(java.util.Arrays.equals(counts,new int[]{0,94,3,3,0}),"Wrong wild crop probabilities");
        int family=0;
        for(String id:SeasonCrop.cultivarIds()) {
            var block=BuiltInRegistries.BLOCK.get(Xbgd.id(id+"_crop"));
            for(int grade:new int[]{CropHarvest.NORMAL,CropHarvest.ODD,CropHarvest.BOUNTIFUL}) {
                var wild=block.defaultBlockState().setValue(SeasonCrop.WILD,true)
                        .setValue(SeasonCrop.STAGE,SeasonCrop.RIPE).setValue(SeasonCrop.FRUIT_VARIANT,grade);
                var drops=wild.getDrops(new LootParams.Builder(helper.getLevel()));
                helper.assertTrue(drops.getFirst().is(PlantCatalog.variant(family,grade).getItem())
                        && drops.getLast().is(SeasonCrop.seeds(family).getItem()),"Wrong wild drop for "+id);
            }
            family++;
        }
        helper.succeed();
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void shovelDistinguishesAirStoneGrassAndHole(GameTestHelper helper) {
        var player = CreatureGameTests.mockPlayer(helper);
        var level = helper.getLevel();
        var floor = helper.absolutePos(new BlockPos(3, 2, 3)).atY(238);
        try {
            player.setPos(floor.getX() + .5, floor.getY() + 1, floor.getZ() - 1.5);
            player.setYRot(0);
            player.setXRot(0);
            level.setBlockAndUpdate(floor, Blocks.STONE.defaultBlockState());
            helper.assertTrue(ShovelGround.aim(player).stroke() == ShovelGround.Stroke.MISS, "Missed swing");
            player.setXRot(39);
            var stone = ShovelGround.aim(player);
            helper.assertTrue(stone.pos().equals(floor) && stone.stroke() == ShovelGround.Stroke.BOUNCE
                    && ShovelGround.target(player) == null, "Stone must rebound without becoming diggable");
            level.setBlockAndUpdate(floor, Blocks.GRASS_BLOCK.defaultBlockState());
            helper.assertTrue(ShovelGround.aim(player).stroke() == ShovelGround.Stroke.DIG, "Dig on grass");
            level.setBlockAndUpdate(floor.above(), ShovelGround.HOLE.get().defaultBlockState());
            helper.assertTrue(ShovelGround.aim(player).stroke() == ShovelGround.Stroke.FILL, "Fill existing hole");
        } finally {
            level.getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void plantingHighlightsOnlyPreparedSoil(GameTestHelper helper) {
        var level = helper.getLevel();
        var center = helper.absolutePos(new BlockPos(3, 3, 3));
        var player = CreatureGameTests.mockPlayer(helper);
        try {
            player.setPos(center.getX() + .5, center.getY(), center.getZ() - .5);
            player.setYRot(0);
            var hit = new net.minecraft.world.phys.BlockHitResult(center.getCenter(), net.minecraft.core.Direction.UP,
                    center.below(), false);
            var seed = SeasonCrop.seeds(SeasonCrop.cultivarIds().indexOf("tomato"));
            var forward = player.getDirection();
            for (int row = 0; row < 2; row++) for (int col = -1; col <= 1; col++) {
                var surface = center.relative(forward, row).relative(forward.getClockWise(), col);
                level.setBlockAndUpdate(surface.below(), Blocks.GRASS_BLOCK.defaultBlockState());
                level.setBlockAndUpdate(surface, Blocks.AIR.defaultBlockState());
            }
            helper.assertTrue(PrecisionPlanting.plots(player, hit, seed).stream()
                            .noneMatch(plot -> PrecisionPlanting.showCultivatedPlot(level, plot)),
                    "Plain grass must not display any planting markers");
            for (int row = 0; row < 2; row++) for (int col = -1; col <= 1; col++) {
                var surface = center.relative(forward, row).relative(forward.getClockWise(), col);
                level.setBlockAndUpdate(surface.below(), Blocks.FARMLAND.defaultBlockState());
            }
            helper.assertTrue(PrecisionPlanting.plots(player, hit, seed).stream()
                            .filter(plot -> PrecisionPlanting.showCultivatedPlot(level, plot)).count() == 6,
                    "Six empty reachable farmland blocks should display six planting markers");
            helper.assertTrue(!PrecisionPlanting.showCultivatedPlot(level, new PrecisionPlanting.Plot(center, false)),
                    "An unavailable treatment must not draw even on farmland");
            level.setBlockAndUpdate(center.below(), Blocks.GRASS_BLOCK.defaultBlockState());
            level.setBlockAndUpdate(center, ShovelGround.HOLE.get().defaultBlockState());
            helper.assertTrue(!PrecisionPlanting.canBatchSow(level, center)
                            && !PrecisionPlanting.showCultivatedPlot(level, new PrecisionPlanting.Plot(center, true)),
                    "A planting hole on grass is not farmland");
        } finally {
            level.getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void precisionTreatmentChargesOnlyOnSuccess(GameTestHelper helper) {
        var level = helper.getLevel();
        var pos = helper.absolutePos(new BlockPos(3, 3, 3)).atY(245);
        var profile = new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "crop-test");
        var cookie = net.minecraft.server.network.CommonListenerCookie.createInitial(profile, false);
        var player = new net.minecraft.server.level.ServerPlayer(level.getServer(), level, profile, cookie.clientInformation());
        var connection = new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND);
        var channel = new io.netty.channel.embedded.EmbeddedChannel(connection);
        level.getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        CreatureGameTests.registerTestChannels(player);
        try {
            player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            player.setPos(pos.getX() + .5, pos.getY() + 1, pos.getZ() - 1.5);
            level.setBlockAndUpdate(pos.above(), Blocks.AIR.defaultBlockState());
            var state = Xbgd.state(player);
            state.changeStrength(2 - state.strength());
            Xbgd.commit(player, state, false);
            var water = new ItemStack(Items.WATER_BUCKET);
            player.getInventory().setItem(0, water);
            var hit = new net.minecraft.world.phys.BlockHitResult(pos.getCenter(), net.minecraft.core.Direction.UP, pos, false);
            level.setBlockAndUpdate(pos, Blocks.GRASS_BLOCK.defaultBlockState());
            PrecisionPlanting.finish(player, 0, false, water, hit);
            helper.assertTrue(Xbgd.state(player).strength() == 2 && player.getInventory().getItem(0).is(Items.WATER_BUCKET),
                    "Watering grass must not consume material or strength");
            level.setBlockAndUpdate(pos, Blocks.FARMLAND.defaultBlockState());
            PrecisionPlanting.finish(player, 0, false, water, hit);
            helper.assertTrue(Xbgd.state(player).strength() == 1 && player.getInventory().getItem(0).is(Items.BUCKET),
                    "Watering farmland should cost one strength and use the water");
            player.getInventory().setItem(0, water);
            PrecisionPlanting.finish(player, 0, false, water, hit);
            helper.assertTrue(Xbgd.state(player).strength() == 1 && player.getInventory().getItem(0).is(Items.WATER_BUCKET),
                    "Watering already wet farmland must not charge again");
            var crop = BuiltInRegistries.BLOCK.get(Xbgd.id("tomato_crop")).defaultBlockState();
            level.setBlockAndUpdate(pos.above(), crop);
            var plant = (SeasonCrop.Plot) level.getBlockEntity(pos.above());
            plant.refresh(level, pos.above(), crop, MarketData.day(MarketData.now()));
            var fertilizer = new ItemStack(BuiltInRegistries.ITEM.get(Xbgd.id("quality_fertilizer")), 2);
            player.getInventory().setItem(0, fertilizer);
            PrecisionPlanting.finish(player, 0, false, fertilizer, hit);
            helper.assertTrue(Xbgd.state(player).strength() == 0 && fertilizer.getCount() == 1
                            && level.getBlockState(pos.above()).getValue(SeasonCrop.FED) == CropFertilizer.QUALITY,
                    "One successful application must charge one strength and consume one fertilizer");
        } finally {
            level.getServer().getPlayerList().remove(player);
            channel.finishAndReleaseAll();
        }
        helper.succeed();
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void fertilizerIsExclusiveAndReplacesWater(GameTestHelper helper) {
        var level = helper.getLevel();
        var crop = (SeasonCrop) BuiltInRegistries.BLOCK.get(Xbgd.id("tomato_crop"));
        var wheat = BuiltInRegistries.BLOCK.get(Xbgd.id("wheat_crop")).defaultBlockState();
        long today = MarketData.day(MarketData.now());
        var choices = java.util.List.of(CropFertilizer.ROOT, CropFertilizer.QUALITY, CropFertilizer.YIELD);
        for (int index = 0; index < choices.size(); index++) {
            var fertilizer = choices.get(index);
            var item = BuiltInRegistries.ITEM.get(Xbgd.id(switch (fertilizer) {
                case ROOT -> "quick_root_fertilizer";
                case QUALITY -> "quality_fertilizer";
                case YIELD -> "yield_fertilizer";
                default -> throw new IllegalStateException();
            }));
            helper.assertTrue(PrecisionPlanting.treatment(new ItemStack(item)), "Fertilizer missing from precision mode");
            var pos = helper.absolutePos(new BlockPos(index + 1, 2, 1));
            var sprout = crop.defaultBlockState();
            level.setBlockAndUpdate(pos.below(), Blocks.FARMLAND.defaultBlockState());
            level.setBlockAndUpdate(pos, sprout);
            var plot = (SeasonCrop.Plot) level.getBlockEntity(pos);
            plot.refresh(level, pos, sprout, today);
            helper.assertTrue(SeasonCrop.feed(level, pos, fertilizer), "Could not fertilize a dry plot");
            var treated = level.getBlockState(pos);
            helper.assertTrue(treated.getValue(SeasonCrop.FED) == fertilizer && !treated.getValue(SeasonCrop.WATERED)
                            && SeasonCrop.canWater(treated) == (fertilizer == CropFertilizer.ROOT),
                    "Quality and yield fertilizer should replace water without recording a watering action");
            for (var second : choices) {
                helper.assertTrue(!SeasonCrop.feed(level, pos, second), "A second fertilizer was accepted");
            }
            if (fertilizer == CropFertilizer.ROOT) {
                helper.assertTrue(SeasonCrop.water(level, pos), "Quick-root fertilizer should still allow watering");
                treated = level.getBlockState(pos);
            }
            plot.refresh(level, pos, treated, today + 1);
            helper.assertTrue(SeasonCrop.ripe(level.getBlockState(pos)) == (fertilizer == CropFertilizer.ROOT),
                    "Only the quick-root fertilizer should shorten growth");
            plot.refresh(level, pos, level.getBlockState(pos), today + 2);
            if (fertilizer.replacesWater()) {
                var ripe = level.getBlockState(pos);
                helper.assertTrue(ripe.getValue(SeasonCrop.FRUIT_VARIANT) != CropHarvest.SMALL,
                        "Fertilized but unwatered crop received the dry-plot downgrade");
                var player = CreatureGameTests.mockPlayer(helper);
                player.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
                var hit = new net.minecraft.world.phys.BlockHitResult(pos.getCenter(), net.minecraft.core.Direction.UP, pos, false);
                helper.assertTrue(crop.useWithoutItem(ripe, level, pos, player, hit).consumesAction(), "Harvest did not succeed");
                var regrowth = level.getBlockState(pos);
                helper.assertTrue(regrowth.getValue(SeasonCrop.FED) == fertilizer && !SeasonCrop.canWater(regrowth)
                                && !SeasonCrop.feed(level, pos, CropFertilizer.ROOT),
                        "Harvesting unlocked a second fertilizer or lost the watering replacement");
                level.getServer().getPlayerList().remove(player);
            }
        }
        helper.assertTrue(!SeasonCrop.canFeed(wheat, CropFertilizer.ROOT)
                        && SeasonCrop.canFeed(wheat, CropFertilizer.QUALITY) && SeasonCrop.canFeed(wheat, CropFertilizer.YIELD),
                "Only quick-root fertilizer should be restricted to multi-day crops");
        helper.assertTrue(CropFertilizer.QUALITY.qualityPoints(2, false) == 2100
                        && CropFertilizer.YIELD.yieldPoints(2, false) == 160
                        && CropFertilizer.YIELD.yieldPoints(2, true) == 160,
                "Fertilizer did not reach its harvest bracket or stacked water twice");
        helper.succeed();
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void threeHarvestCycle(GameTestHelper helper) {
        var level = helper.getLevel();
        var pos = helper.absolutePos(new BlockPos(1, 2, 1)).atY(246);
        level.setBlockAndUpdate(pos.below(), Blocks.FARMLAND.defaultBlockState());
        var hit = new net.minecraft.world.phys.BlockHitResult(pos.getCenter(), net.minecraft.core.Direction.UP, pos, false);
        var player = CreatureGameTests.mockPlayer(helper);
        player.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
        try {
            for (var name : SeasonCrop.cultivarIds()) {
                var crop = (SeasonCrop) BuiltInRegistries.BLOCK.get(Xbgd.id(name + "_crop"));
                if (crop.harvests() != 3) continue;
                level.setBlockAndUpdate(pos, crop.defaultBlockState().setValue(SeasonCrop.STAGE, SeasonCrop.RIPE));
                var plot = (SeasonCrop.Plot) level.getBlockEntity(pos);
                long today = MarketData.day(MarketData.now());
                for (int n = 1; n <= 3; n++) {
                    var ripe = level.getBlockState(pos);
                    helper.assertTrue(SeasonCrop.ripe(ripe) && plot.currentHarvest() == n, name + " missing harvest " + n);
                    helper.assertTrue(crop.useWithoutItem(ripe, level, pos, player, hit).consumesAction(), name + " pickup " + n);
                    var bare = level.getBlockState(pos);
                    level.getBlockState(pos.below()).randomTick(level, pos.below(), level.random);
                    helper.assertTrue(level.getBlockState(pos.below()).is(Blocks.FARMLAND) && level.getBlockState(pos) == bare,
                            name + " disappeared on a dry farmland tick");
                    helper.assertTrue(!crop.useWithoutItem(bare, level, pos, player, hit).consumesAction(), name + " repeated pickup");
                    if (n == 3) {
                        plot.refresh(level, pos, bare, today + 5);
                        helper.assertTrue(level.getBlockState(pos).getValue(SeasonCrop.STAGE) == SeasonCrop.WITHERED
                                        && plot.currentHarvest() == 3 && !SeasonCrop.canWater(bare)
                                        && !SeasonCrop.canFeed(bare, CropFertilizer.ROOT), name + " did not stay withered");
                        break;
                    }
                    var saved = plot.saveWithoutMetadata(level.registryAccess());
                    helper.assertTrue(saved.getLong("ready") == today + 1 && saved.getLong("last_day") == today
                                    && bare.getValue(SeasonCrop.STAGE) == SeasonCrop.REGROWING
                                    && plot.currentHarvest() == n + 1, name + " wrong next harvest");
                    level.removeBlock(pos, false);
                    level.setBlockAndUpdate(pos, bare);
                    plot = (SeasonCrop.Plot) level.getBlockEntity(pos);
                    plot.loadWithComponents(saved, level.registryAccess());
                    plot.refresh(level, pos, bare, today);
                    helper.assertTrue(level.getBlockState(pos) == bare && plot.currentHarvest() == n + 1,
                            name + " regrew on the same day or lost harvest counter on reload");
                    // Force the worst possible drought roll, with neither water nor fertilizer.
                    plot.refresh(level, pos, bare, ++today, bound -> 0);
                }
                level.removeBlock(pos, false);
                player.getInventory().clearContent();
            }
        } finally {
            level.getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void existingPickedCropAcceptsQuickRoot(GameTestHelper helper) {
        var level = helper.getLevel();
        var pos = helper.absolutePos(new BlockPos(1, 2, 1)).atY(244);
        level.setBlockAndUpdate(pos.below(), Blocks.FARMLAND.defaultBlockState());
        var crop = BuiltInRegistries.BLOCK.get(Xbgd.id("tomato_crop"));
        var old = crop.defaultBlockState().setValue(SeasonCrop.STAGE, SeasonCrop.GROWING);
        level.setBlockAndUpdate(pos, old);
        var plot = (SeasonCrop.Plot) level.getBlockEntity(pos);
        long today = MarketData.day(MarketData.now());
        var tag = new net.minecraft.nbt.CompoundTag();
        tag.putLong("last_day", today);
        tag.putLong("ready", today + 1);
        tag.putInt("harvested", 1);
        plot.loadWithComponents(tag, level.registryAccess());
        plot.refresh(level, pos, old, today);
        helper.assertTrue(level.getBlockState(pos).getValue(SeasonCrop.STAGE) == SeasonCrop.REGROWING
                        && plot.currentHarvest() == 2 && plot.daysRemaining() == 1, "Old second harvest not migrated");
        helper.assertTrue(SeasonCrop.feed(level, pos, CropFertilizer.ROOT)
                        && SeasonCrop.ripe(level.getBlockState(pos)) && plot.currentHarvest() == 2
                        && !SeasonCrop.feed(level, pos, CropFertilizer.ROOT), "Quick-root must ripen just the pending crop");
        helper.succeed();
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void cropHarvestWeightBoundaries(GameTestHelper helper) {
        helper.assertTrue(CropHarvest.count(1, 49, 999) == 1 && CropHarvest.count(1, 50, 850) == 2
                        && CropHarvest.count(2, 50, 999) == 2 && CropHarvest.count(2, 100, 950) == 3,
                "One- and two-day yield thresholds must select the correct bracket");
        helper.assertTrue(CropHarvest.variant(1, 950, 199, false) == CropHarvest.SMALL
                        && CropHarvest.variant(2, 2000, 919, true) == CropHarvest.NORMAL
                        && CropHarvest.variant(2, 2000, 920, true) == CropHarvest.ODD
                        && CropHarvest.variant(2, 2000, 959, false) == CropHarvest.BOUNTIFUL
                        && CropHarvest.variant(2, 2000, 960, false) == CropHarvest.CROWN,
                "Quality weighting must not lose rolls at category boundaries");
        helper.succeed();
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void cropHarvestMatchesVisibleFruit(GameTestHelper helper) {
        for (String name : SeasonCrop.cultivarIds()) {
            var crop = (SeasonCrop) BuiltInRegistries.BLOCK.get(Xbgd.id(name + "_crop"));
            var ripe = crop.defaultBlockState().setValue(SeasonCrop.STAGE, SeasonCrop.RIPE);
            for (int variant = 0; variant < 5; variant++) for (int count = 1; count <= 3; count++) {
                var state = ripe.setValue(SeasonCrop.FRUIT_VARIANT, variant).setValue(SeasonCrop.FRUIT_COUNT, count);
                var fruit = crop.produce(state, 1).getFirst();
                helper.assertTrue(fruit.is(PlantCatalog.variant(crop.family(), variant).getItem())
                                && fruit.getCount() == (CropHarvest.multiple(variant) ? count : 1),
                        "Harvest item or visible count mismatch for " + name);
            }
        }
        helper.succeed();
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void cropWaterEvaporatesAtDawn(GameTestHelper helper) {
        var level = helper.getLevel();
        var pos = helper.absolutePos(new BlockPos(1, 2, 1));
        var crop = (SeasonCrop) BuiltInRegistries.BLOCK.get(Xbgd.id("tomato_crop"));
        var watered = crop.defaultBlockState().setValue(SeasonCrop.WATERED, true);
        level.setBlockAndUpdate(pos.below(), Blocks.FARMLAND.defaultBlockState());
        level.setBlockAndUpdate(pos, watered);
        var plot = (SeasonCrop.Plot) level.getBlockEntity(pos);
        plot.refresh(level, pos, watered, 10);
        plot.refresh(level, pos, watered, 11);
        var growing = level.getBlockState(pos);
        helper.assertTrue(growing.getValue(SeasonCrop.STAGE) == SeasonCrop.GROWING && SeasonCrop.canWater(growing),
                "A watered sprout should advance and be dry the next day");
        var rewatered = growing.setValue(SeasonCrop.WATERED, true);
        level.setBlockAndUpdate(pos, rewatered);
        plot.refresh(level, pos, rewatered, 12);
        var mature = level.getBlockState(pos);
        plot.refresh(level, pos, mature, 12, bound -> { throw new AssertionError("Rolled twice on the same day"); });
        helper.assertTrue(SeasonCrop.ripe(mature) && mature == level.getBlockState(pos)
                        && !mature.getValue(SeasonCrop.WATERED)
                        && mature.getValue(SeasonCrop.FRUIT_VARIANT) != CropHarvest.SMALL,
                "A hydrated crop should not roll small or change its mature harvest");
        helper.succeed();
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void cropDroughtUsesEachMissedDay(GameTestHelper helper) {
        var level = helper.getLevel();
        var pos = helper.absolutePos(new BlockPos(1, 2, 1));
        var crop = BuiltInRegistries.BLOCK.get(Xbgd.id("tomato_crop"));
        var wet = crop.defaultBlockState().setValue(SeasonCrop.WATERED, true);
        level.setBlockAndUpdate(pos.below(), Blocks.FARMLAND.defaultBlockState());
        level.setBlockAndUpdate(pos, wet);
        var plot = (SeasonCrop.Plot) level.getBlockEntity(pos);
        var dryRolls = new java.util.concurrent.atomic.AtomicInteger();
        plot.refresh(level, pos, wet, 10);
        plot.refresh(level, pos, wet, 13, bound -> bound == 100 && dryRolls.incrementAndGet() == 2 ? 0 : bound - 1);
        var wilted = level.getBlockState(pos);
        helper.assertTrue(dryRolls.get() == 2 && wilted.getValue(SeasonCrop.STAGE) == SeasonCrop.WITHERED
                        && !wilted.getValue(SeasonCrop.WATERED) && !SeasonCrop.canWater(wilted),
                "Unloaded plots should consume the recorded water once and evaluate each later dry day");
        helper.succeed();
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void wildCropBiomeProfiles(GameTestHelper helper) {
        var registries = helper.getLevel().registryAccess();
        var biomes = registries.registryOrThrow(Registries.BIOME);
        var feature = registries.registryOrThrow(Registries.PLACED_FEATURE)
                .getHolderOrThrow(ResourceKey.create(Registries.PLACED_FEATURE, Xbgd.id("wild_crops"))).value();
        var plains = biomes.getHolderOrThrow(Biomes.PLAINS);
        var swamp = biomes.getHolderOrThrow(Biomes.SWAMP);
        var jungle = biomes.getHolderOrThrow(Biomes.JUNGLE);
        var ocean = biomes.getHolderOrThrow(Biomes.OCEAN);
        helper.assertTrue(WildCropFeature.cropsFor(plains).contains("wheat")
                        && !WildCropFeature.cropsFor(plains).contains("pineapple")
                        && WildCropFeature.cropsFor(swamp).contains("rice")
                        && WildCropFeature.cropsFor(jungle).contains("pineapple")
                        && WildCropFeature.cropsFor(ocean).isEmpty(),
                "Wild crop profiles did not distinguish plains, swamp, jungle and ocean");
        helper.assertTrue(plains.value().getGenerationSettings().hasFeature(feature)
                        && swamp.value().getGenerationSettings().hasFeature(feature)
                        && jungle.value().getGenerationSettings().hasFeature(feature)
                        && !ocean.value().getGenerationSettings().hasFeature(feature),
                "The biome modifier did not install the feature only in eligible biomes");
        var available = biomes.holders().flatMap(biome -> WildCropFeature.cropsFor(biome).stream()).distinct().toList();
        helper.assertTrue(available.size() == SeasonCrop.cultivarIds().size()
                && available.containsAll(SeasonCrop.cultivarIds()), "A crop is missing from wild generation");
        helper.succeed();
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void wildCropSoilAndDrops(GameTestHelper helper) {
        var level = helper.getLevel();
        var pos = helper.absolutePos(new BlockPos(1, 2, 1));
        var block = BuiltInRegistries.BLOCK.get(Xbgd.id("tomato_crop"));
        var sown = block.defaultBlockState();
        var wild = sown.setValue(SeasonCrop.WILD, true).setValue(SeasonCrop.STAGE, SeasonCrop.RIPE)
                .setValue(SeasonCrop.FRUIT_COUNT, 2);
        level.setBlockAndUpdate(pos.below(), Blocks.GRASS_BLOCK.defaultBlockState());
        helper.assertTrue(!sown.canSurvive(level, pos) && wild.canSurvive(level, pos),
                "Natural ground should only support the wild state");
        level.setBlockAndUpdate(pos, wild);
        var drops = wild.getDrops(new LootParams.Builder(level));
        int family = SeasonCrop.cultivarIds().indexOf("tomato");
        helper.assertTrue(drops.size() == 2 && drops.getFirst().is(PlantCatalog.variant(family, 1).getItem())
                        && drops.getFirst().getCount() == 2 && drops.getLast().is(SeasonCrop.seeds(family).getItem()),
                "A wild crop must drop the displayed produce and a replantable seed");
        level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
        helper.assertTrue(level.isEmptyBlock(pos), "The wild crop survived removal of its substrate");
        level.setBlockAndUpdate(pos.below(), Blocks.FARMLAND.defaultBlockState());
        helper.assertTrue(sown.canSurvive(level, pos), "Sown crops no longer accept farmland");
        helper.succeed();
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void cropIngredientTags(GameTestHelper helper) {
        var cultivars = SeasonCrop.cultivarIds();
        for (int index = 0; index < cultivars.size(); index++) {
            String id = cultivars.get(index);
            String path = id.equals("melon") ? "sweet_melon" : id;
            var produce = Ingredient.of(TagKey.create(Registries.ITEM, common("crops/" + path)));
            var seed = Ingredient.of(TagKey.create(Registries.ITEM, common("seeds/" + path)));
            for (int quality = 0; quality < 5; quality++) {
                helper.assertTrue(produce.test(PlantCatalog.variant(index, quality)), "Missing produce tag: " + id);
            }
            helper.assertTrue(seed.test(SeasonCrop.seeds(index)), "Missing seed tag: " + id);
        }
        var sweetMelon = Ingredient.of(TagKey.create(Registries.ITEM, common("crops/sweet_melon")));
        helper.assertTrue(!sweetMelon.test(new ItemStack(Items.MELON_SLICE)), "Sweet melon matched watermelon");
        var chili = Ingredient.of(TagKey.create(Registries.ITEM, common("crops/chilipepper")));
        helper.assertTrue(chili.test(PlantCatalog.variant(cultivars.indexOf("pepper"), 1)), "Missing chili pepper alias");
        helper.succeed();
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void optionalModCropInterop(GameTestHelper helper) {
        checkSeed(helper, "farmersdelight:tomato_seeds", "tomato");
        checkSeed(helper, "farmersdelight:cabbage_seeds", "cabbage");
        checkSeed(helper, "farmersdelight:rice", "rice");
        checkSeed(helper, "kaleidoscope_cookery:chili_seed", "pepper");
        checkSeed(helper, "kaleidoscope_cookery:rice", "rice");
        checkSeed(helper, "kaleidoscope_cookery:lettuce_seed", null);
        checkSeed(helper, "kaleidoscope_chinesefood:eggplant_seed", "eggplant");
        if (BuiltInRegistries.ITEM.containsKey(ResourceLocation.parse("farmersdelight:tomato"))) {
            var sauce = helper.getLevel().getRecipeManager()
                    .byKey(ResourceLocation.parse("farmersdelight:cooking/tomato_sauce"));
            var tomato = PlantCatalog.variant(SeasonCrop.cultivarIds().indexOf("tomato"), 1);
            helper.assertTrue(sauce.isPresent() && sauce.get().value().getIngredients().stream()
                    .anyMatch(ingredient -> ingredient.test(tomato)), "Farmer's Delight tomato sauce rejected our tomato");
        }
        helper.succeed();
    }

    private static void checkSeed(GameTestHelper helper, String id, String crop) {
        var key = ResourceLocation.parse(id);
        if (!BuiltInRegistries.ITEM.containsKey(key)) return;
        var seed = new ItemStack(BuiltInRegistries.ITEM.get(key));
        int expected = crop == null ? -1 : SeasonCrop.cultivarIds().indexOf(crop);
        helper.assertTrue(CropCompatibility.externalSeedFamily(seed) == expected, "Wrong compatibility mapping: " + id);
    }

    private static ResourceLocation common(String path) {
        return ResourceLocation.fromNamespaceAndPath("c", path);
    }
}
