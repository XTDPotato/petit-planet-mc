package xbgd;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(Xbgd.ID)
@PrefixGameTestTemplate(false)
public final class WeedGameTests {
    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void pickupPreservesToolAndPendingSwitch(GameTestHelper helper) {
        var player = CreatureGameTests.mockPlayer(helper);
        var bag = new BackpackStorage();
        for (var tool : java.util.List.of(Xbgd.ROD, Xbgd.NET, Xbgd.SHOVEL, Xbgd.PICK, Xbgd.TONGS))
            bag.add(tool.get().getDefaultInstance());
        Xbgd.saveBackpack(player,bag);
        int tongs = 0, pick = 0;
        for (var entry : bag.entries()) {
            int slot = entry.slot();
            if (entry.stack().is(Xbgd.TONGS.get())) { tongs = slot; continue; }
            if (entry.stack().is(Xbgd.PICK.get())) pick = slot;
            Showcase.start(player,slot);
            ParcelActions.begin(player,true);
            Showcase.tick(player);
            helper.assertTrue(Showcase.held(player,slot), "Pickup cleared " + entry.stack());
            ParcelActions.clear(player);
            Showcase.clear(player);
        }
        final int expected = pick;
        BackpackTools.equip(player,tongs);
        Showcase.start(player,expected);
        ParcelActions.begin(player,true);
        BackpackTools.tick(player);
        helper.runAfterDelay(ParcelActions.PICKUP_DURATION+2, () -> {
            try {
                ParcelActions.tick(player);
                BackpackTools.tick(player);
                helper.assertTrue(Showcase.held(player,expected), "Lost pending pick selection during pickup");
                BackpackTools.equip(player,0);
                helper.assertTrue(Showcase.heldSlot(player)==-1, "Explicit hand selection failed");
            } finally {
                BackpackTools.reset(player);
                ParcelActions.clear(player);
                helper.getLevel().getServer().getPlayerList().remove(player);
            }
            helper.succeed();
        });
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void weedPickupAwardsMaterialOnly(GameTestHelper helper) {
        var material = new ItemStack(WeedPatch.ITEM.get());
        var blockItem = new ItemStack(WeedPatch.BLOCK_ITEM.get());
        helper.assertTrue(!(material.getItem() instanceof BlockItem) && GroundParcel.belongs(material)
                && !PlantCatalog.contains(material), "Picked weeds must be non-placeable backpack materials");
        helper.assertTrue(blockItem.getItem() instanceof BlockItem block && block.getBlock() == WeedPatch.BLOCK.get()
                && !GroundParcel.belongs(blockItem), "The creative block must be placeable but excluded from the backpack");
        var pos = new BlockPos(2, 2, 2);
        helper.setBlock(pos.below(), Blocks.GRASS_BLOCK);
        var player = CreatureGameTests.mockPlayer(helper);
        try {
            player.setPos(Vec3.atBottomCenterOf(helper.absolutePos(pos)).add(0, 0, 1));
            var bag = Xbgd.backpack(player);
            bag.add(Xbgd.TONGS.get().getDefaultInstance());
            int toolSlot = bag.entries().iterator().next().slot();
            Xbgd.saveBackpack(player, bag);
            BackpackTools.equip(player, toolSlot);
            GroundParcel.pickUpNearby(player);
            helper.assertTrue(BackpackTools.hasTongs(player), "Pickup with no target stowed the tongs");

            helper.setBlock(pos, WeedPatch.BLOCK.get());
            WeedPatch.pickUp(player);
            helper.assertBlockPresent(Blocks.AIR, pos);
            var stored = Xbgd.backpack(player);
            helper.assertTrue(BackpackTools.hasTongs(player) && BackpackTools.anchorSlot(player)==toolSlot
                    && stored.get(toolSlot).stack().is(Xbgd.TONGS.get()), "Weeding unequipped the tongs");
            var entries = java.util.stream.StreamSupport.stream(stored.entries().spliterator(), false)
                    .filter(entry -> entry.slot() != toolSlot).toList();
            helper.assertTrue(entries.size() == 1 && entries.getFirst().stack().is(material.getItem())
                    && entries.getFirst().count() == 1,
                    "F pickup must award exactly one weed material");
        } finally {
            BackpackTools.reset(player);
            ParcelActions.clear(player);
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void shovelCollectsOnlyTargetWeedAtImpact(GameTestHelper helper) {
        digWeed(helper, false);
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void shovelDoesNotDuplicateRemovedWeed(GameTestHelper helper) {
        digWeed(helper, true);
    }

    private static void digWeed(GameTestHelper helper, boolean removed) {
        var level = helper.getLevel();
        var pos = helper.absolutePos(new BlockPos(2, 2, 2)).atY(243);
        // The default mock is always creative and skips the ordinary digging cost.
        var profile = new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "weed-dig-test");
        var cookie = net.minecraft.server.network.CommonListenerCookie.createInitial(profile, false);
        var player = new net.minecraft.server.level.ServerPlayer(level.getServer(), level, profile, cookie.clientInformation());
        var connection = new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND);
        var channel = new io.netty.channel.embedded.EmbeddedChannel(connection);
        level.getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        CreatureGameTests.registerTestChannels(player);
        player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        player.setNoGravity(true);
        player.setYRot(0);
        player.setXRot(39);
        player.setPos(Vec3.atBottomCenterOf(pos.north(2)));
        level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(pos, WeedPatch.BLOCK.get().defaultBlockState());
        helper.assertTrue(ShovelGround.target(player) == null, "Weeds cannot make stone diggable");
        level.setBlockAndUpdate(pos.below(), Blocks.GRASS_BLOCK.defaultBlockState());
        level.setBlockAndUpdate(pos.east().below(), Blocks.GRASS_BLOCK.defaultBlockState());
        level.setBlockAndUpdate(pos.east(), WeedPatch.BLOCK.get().defaultBlockState());
        helper.assertTrue(pos.equals(ShovelGround.target(player)), "Shovel missed weed");
        // The weed outline is inset by one pixel. Aim through the gap at the grass itself.
        player.setPos(Vec3.atBottomCenterOf(pos.north(2)).add(.47, 0, 0));
        helper.assertTrue(pos.equals(ShovelGround.target(player)), "Shovel missed exposed grass edge");
        player.setOnGround(true);
        var meals = new MealState();
        meals.changeStrength(3);
        Xbgd.store(player, meals, java.util.List.of(Xbgd.SHOVEL.get().getDefaultInstance()));
        Showcase.start(player, Xbgd.backpack(player).entries().iterator().next().slot());
        ShovelGround.start(player);
        helper.assertTrue(ShovelGround.busy(player), "Dig did not start");
        helper.runAfterDelay(ShovelGround.DIG_HIT - 1, () -> {
            ShovelGround.tick(player);
            helper.assertTrue(level.getBlockState(pos).is(WeedPatch.BLOCK.get()), "Weed disappeared before impact");
            if (removed) level.removeBlock(pos, false);
        });
        helper.runAfterDelay(ShovelGround.DIG_HIT, () -> {
            try {
                ShovelGround.tick(player);
                helper.assertTrue(level.getBlockState(pos).is(removed ? Blocks.AIR : ShovelGround.HOLE.get())
                        && level.getBlockState(pos.east()).is(WeedPatch.BLOCK.get()), "Wrong dig location or hole");
                long count = java.util.stream.StreamSupport.stream(Xbgd.backpack(player).entries().spliterator(), false)
                        .filter(entry -> entry.stack().is(WeedPatch.ITEM.get())).mapToLong(BackpackStorage.Entry::count).sum();
                helper.assertTrue(count == (removed ? 0 : 1), "Incorrect weed count: " + count);
                helper.assertTrue(Xbgd.state(player).strength() == (removed ? 3 : 2), "Incorrect shovel strength cost");
                helper.assertTrue(level.getEntitiesOfClass(WeedLift.class, new AABB(pos)).size() == count
                        && !ParcelActions.active(player) && Showcase.holdingShovel(player), "Incorrect pickup animation");
                player.setPos(Vec3.atBottomCenterOf(pos.north(2)));
                if (!removed) helper.assertTrue(ShovelGround.aim(player).stroke() == ShovelGround.Stroke.FILL,
                        "Weeded hole cannot be filled");
            } finally {
                BackpackTools.reset(player);
                level.getEntitiesOfClass(WeedLift.class, new AABB(pos)).forEach(WeedLift::discard);
                level.removeBlock(pos.below(), false);
                level.removeBlock(pos.east().below(), false);
                level.getServer().getPlayerList().remove(player);
                channel.finishAndReleaseAll();
            }
            helper.succeed();
        });
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void weedClusterUsesEmptyGrassCells(GameTestHelper helper) {
        var level = helper.getLevel();
        var grass = new BlockPos(3, 2, 3);
        for (var pos : BlockPos.betweenClosed(grass.offset(-3, 0, -3), grass.offset(3, 0, 3))) {
            helper.setBlock(pos, Blocks.AIR);
            helper.setBlock(pos.below(), pos.getX() < grass.getX() ? Blocks.DIRT : Blocks.GRASS_BLOCK);
        }
        helper.setBlock(grass, Blocks.STONE);
        var feature = level.registryAccess().registryOrThrow(Registries.CONFIGURED_FEATURE)
                .getOrThrow(ResourceKey.create(Registries.CONFIGURED_FEATURE, Xbgd.id("weed_cluster")));
        var generator = level.getChunkSource().getGenerator();
        int total = 0;
        var origin = helper.absolutePos(grass);
        for (int seed = 0; seed < 16; seed++) {
            feature.place(level, generator, RandomSource.create(seed * 15331L), origin);
        }
        for (var pos : BlockPos.betweenClosed(origin.offset(-3, -1, -3), origin.offset(3, 1, 3))) {
            if (!level.getBlockState(pos).is(WeedPatch.BLOCK.get())) continue;
            helper.assertTrue(pos.getY() == origin.getY() && level.getBlockState(pos.below()).is(Blocks.GRASS_BLOCK),
                    "Weeds grew on a non-grass surface");
            total++;
        }
        helper.assertTrue(total > 1, "Cluster should place multiple patches");
        helper.assertBlockPresent(Blocks.STONE, grass);
        helper.succeed();
    }
}
