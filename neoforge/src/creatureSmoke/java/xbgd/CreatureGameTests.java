package xbgd;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.random.WeightedRandomList;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.MobSpawnSettings;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.registration.ChannelAttributes;

@GameTestHolder(Xbgd.ID)
@PrefixGameTestTemplate(false)
public final class CreatureGameTests {
    static ServerPlayer mockPlayer(GameTestHelper helper) {
        var player = helper.makeMockServerPlayerInLevel();
        registerTestChannels(player);
        return player;
    }

    static void registerTestChannels(ServerPlayer player) {
        // Nearby tests can track one another's players and receive their animation packets.
        ChannelAttributes.getOrCreateAdHocChannels(player.connection.getConnection()).addAll(List.of(
                MealNetwork.Snapshot.TYPE.id(), MealNetwork.ShowcaseMotion.TYPE.id(),
                MealNetwork.TongsSnapshot.TYPE.id(), MealNetwork.ExhaustionMotion.TYPE.id(),
                MealNetwork.ParcelMotion.TYPE.id(), MealNetwork.PickMotion.TYPE.id(),
                MealNetwork.ShovelMotion.TYPE.id(), MealNetwork.PlantingMotion.TYPE.id(),
                MealNetwork.OreRevealed.TYPE.id(), MealNetwork.Dialog.TYPE.id(),
                NetCapture.Motion.TYPE.id(), NetCapture.Inspection.TYPE.id(),
                Fishing.Catch.TYPE.id(), CatchJournal.Notice.TYPE.id(),
                DialogChannel.View.TYPE.id(), ShoreKnockdown.Motion.TYPE.id()));
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void exhaustionIgnoresRepeatPresses(GameTestHelper helper) {
        var player = mockPlayer(helper);
        helper.assertTrue(!Exhaustion.onPress(player, false), "Exhausted tool use should be denied");
        long started = Exhaustion.startTick(player);
        helper.assertTrue(started >= 0 && Exhaustion.active(player), "First press should start the animation");
        for (int tick = 1; tick < Exhaustion.DURATION_TICKS; tick++) {
            helper.runAfterDelay(tick, () -> {
                helper.assertTrue(!Exhaustion.onPress(player, false) && !Exhaustion.onPress(player, true),
                        "Tool use should stay locked until the animation ends");
                helper.assertTrue(Exhaustion.startTick(player) == started, "Repeat presses must not restart the animation");
            });
        }
        helper.runAfterDelay(Exhaustion.DURATION_TICKS, () -> {
            helper.assertTrue(!Exhaustion.active(player), "Ignored presses must not extend the lock");
            helper.assertTrue(!Exhaustion.onPress(player, false) && Exhaustion.startTick(player) > started,
                    "A fresh press after the animation ends should start a new animation");
            Exhaustion.clear(player);
            helper.getLevel().getServer().getPlayerList().remove(player);
            helper.succeed();
        });
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void dailyMeteors(GameTestHelper helper) {
        int seen = 0;
        for (int seed = 0; seed < 96; seed++) {
            var random = net.minecraft.util.RandomSource.create(seed * 365791L);
            var schedule = new MeteorSpawns();
            int count = 0;
            int last = -MeteorSpawns.SOLO_GAP_TICKS;
            for (int time = 0; time < 12_000; time += 40) {
                int batch = schedule.trySpawn(time, time, 1, random, () -> true);
                if (batch == 0) continue;
                helper.assertTrue(batch == 1 && time - last >= MeteorSpawns.SOLO_GAP_TICKS,
                        "Meteors spawned together or too close in time");
                last = time;
                count += batch;
            }
            helper.assertTrue(count >= 5 && count <= 8, "Pre-sleep meteor total was outside 5-8: " + count);
            seen |= 1 << (count - 5);
            helper.assertTrue(schedule.trySpawn(23_999, 23_999, 1, random, () -> true) == 0,
                    "Completed day exceeded its quota");
        }
        helper.assertTrue(seen == 0b1111, "Not all four counts were reachable");
        for (int players : new int[]{0, 1, 2, 4, 8}) {
            var rng = net.minecraft.util.RandomSource.create(42);
            var multiplayer = new MeteorSpawns();
            int[] attempts = {0};
            for (int time = 0; time < 24_000; time += 40) {
                int before = attempts[0];
                int count = multiplayer.trySpawn(time, time, players, rng, () -> { attempts[0]++; return true; });
                helper.assertTrue(count <= 1 && attempts[0] - before == count, "Multiple arrivals on one refresh");
                if (time == 4480) multiplayer = new MeteorSpawns(multiplayer.save(new CompoundTag(), helper.getLevel().registryAccess()));
            }
            int base = 5 + net.minecraft.util.RandomSource.create(42).nextInt(4);
            helper.assertTrue(attempts[0] == (players == 0 ? 0 : base + (players - 1) * 3),
                    "Wrong daily quota for " + players + " players: " + attempts[0]);
        }

        var random = net.minecraft.util.RandomSource.create(31);
        var schedule = new MeteorSpawns();
        helper.assertTrue(schedule.trySpawn(23_999, 1000, 1, random, () -> false) == 0, "Failed spawn counted");
        helper.assertTrue(schedule.trySpawn(23_999, 1040, 1, random, () -> true) == 1, "Pending meteor was not retried");
        var saved = schedule.save(new net.minecraft.nbt.CompoundTag(), helper.getLevel().registryAccess());
        var restored = new MeteorSpawns(saved.copy());
        int remaining = 0;
        helper.assertTrue(restored.trySpawn(23_999, 1100, 1, random, () -> true) == 0, "Reload bypassed the batch gap");
        for (long clock = 1640; clock <= 5240; clock += 600)
            remaining += restored.trySpawn(23_999, clock, 1, random, () -> true);
        helper.assertTrue(remaining == saved.getIntArray("Arrivals").length - 1, "Reload reset today's quota");
        helper.assertTrue(restored.trySpawn(47_999, 5840, 1, random, () -> true) == 1, "Next day did not get a new quota");
        helper.assertTrue(restored.trySpawn(23_999, 6440, 1, random, () -> true) == 0,
                "Rewinding time duplicated an earlier day");

        var level = helper.getLevel();
        var player = new net.minecraft.server.level.ServerPlayer(level.getServer(), level,
                new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "meteor-test"),
                net.minecraft.server.level.ClientInformation.createDefault());
        var origin = helper.absolutePos(BlockPos.ZERO);
        var ground = new BlockPos((origin.getX() & ~15) + 8, 280, (origin.getZ() & ~15) + 8);
        for (var pos : BlockPos.betweenClosed(ground.offset(-16, 0, -16), ground.offset(16, 0, 16)))
            level.setBlockAndUpdate(pos, Blocks.STONE.defaultBlockState());
        player.setPos(Vec3.atBottomCenterOf(ground.above()));
        helper.assertTrue(player.getMainHandItem().isEmpty() && MeteorSpawns.spawnNear(player),
                "Meteor could not spawn near a player without a net");
        var meteors = level.getEntitiesOfClass(FlyingMeteor.class, player.getBoundingBox().inflate(17));
        helper.assertTrue(meteors.size() == 1, "Meteor did not spawn inside the local radius");
        var meteor = meteors.getFirst();
        helper.assertTrue(meteor.getDeltaMovement().dot(player.position().subtract(meteor.position())) > 0,
                "Meteor did not fly toward the player");
        helper.assertTrue(meteor.getY() == ground.getY() + 2, "Spawn was not one block over the ground");
        var path = meteor.getDeltaMovement();
        double distance = meteor.position().subtract(player.position()).horizontalDistance();
        helper.assertTrue(distance >= 11 && distance <= 13, "Spawn outside the expected ring");
        helper.assertTrue(MeteorSpawns.clearPass(meteor.position(), path, player.position()), "Meteor passed too close");
        helper.assertTrue(!MeteorSpawns.clearPass(meteor.position(), path, meteor.position().add(1, 0, 0))
                && !MeteorSpawns.clearPass(meteor.position(), path, meteor.position().add(path.scale(120))),
                "Another player near the spawn or in the flight path was ignored");
        helper.assertTrue(!MeteorSpawns.spawnNear(player), "Stacked two meteors near one player");
        double closest = distance;
        boolean inReach = false;
        for (int i = 0; i < 140; i++) {
            meteor.tick();
            double separation = meteor.position().subtract(player.position()).horizontalDistance();
            closest = Math.min(closest, separation);
            if (separation < 3) {
                var aim = meteor.getBoundingBox().getCenter().subtract(player.getEyePosition()).normalize();
                inReach |= NetCapture.target(player, aim) == meteor;
            }
        }
        helper.assertTrue(inReach && closest >= 2.2 && closest <= 2.3, "Meteor never reached net range: " + closest);
        meteor.discard();

        var testFlight = Xbgd.METEOR.get().create(level);
        var start = Vec3.atBottomCenterOf(ground.offset(-2, 2, 0)).add(.35, 0, 0);
        level.setBlockAndUpdate(ground.offset(-1, 1, 0), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(ground.offset(0, 1, 0), Blocks.STONE.defaultBlockState());
        testFlight.setPos(start);
        var wall = ground.east(2).above(2);
        level.setBlockAndUpdate(wall, Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(wall.above(), Blocks.STONE.defaultBlockState());
        helper.assertTrue(!testFlight.canPassNear(start.add(9, 0, 0), new Vec3(.105, 0, 0)),
                "Meteor accepted an obstructed approach");
        level.removeBlock(wall.above(), false);
        level.removeBlock(wall, false);
        testFlight.setDeltaMovement(.105, 0, 0);
        testFlight.tick();
        helper.assertTrue(testFlight.getY() == start.y, "Meteor drifted vertically over level ground");
        for (int i = 0; i < 6; i++) testFlight.tick();
        helper.assertTrue(testFlight.getY() == start.y + 1 && level.noCollision(testFlight),
                "Meteor did not follow a one-block rise");
        for (int i = 0; i < 22; i++) testFlight.tick();
        helper.assertTrue(testFlight.getY() == start.y && level.noCollision(testFlight),
                "Meteor did not descend after crossing the raised ground");
        for (var pos : BlockPos.betweenClosed(ground.offset(-16, 0, -16), ground.offset(16, 1, 16)))
            level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
        helper.succeed();
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void toolSwitch(GameTestHelper helper) {
        var player = mockPlayer(helper);
        var bag = Xbgd.backpack(player);
        bag.add(Xbgd.TONGS.get().getDefaultInstance());
        bag.add(Xbgd.ROD.get().getDefaultInstance());
        bag.add(Xbgd.NET.get().getDefaultInstance());
        Xbgd.saveBackpack(player, bag);
        var slots = bag.entries().iterator();
        int tongs = slots.next().slot(), rod = slots.next().slot(), net = slots.next().slot();

        BackpackTools.equip(player, tongs);
        helper.assertTrue(BackpackTools.hasTongs(player), "Could not equip tongs from empty hand");
        Showcase.start(player, rod);
        int drawRod = BackpackTools.TONGS_HOLSTER_TICKS;
        helper.runAfterDelay(drawRod - 1, () -> {
            BackpackTools.tick(player);
            helper.assertTrue(!BackpackTools.hasTongs(player) && !Showcase.holdingRod(player),
                    "Rod became usable before the tongs finished holstering");
        });
        helper.runAfterDelay(drawRod, () -> {
            BackpackTools.tick(player);
            helper.assertTrue(Showcase.holdingRod(player), "Rod did not draw after the tongs holstered");
        });

        int stowRod = drawRod + 3;
        int drawTongs = stowRod + Showcase.STOW_TICKS;
        helper.runAfterDelay(stowRod, () -> BackpackTools.equip(player, tongs));
        helper.runAfterDelay(drawTongs - 1, () -> {
            BackpackTools.tick(player);
            helper.assertTrue(!BackpackTools.hasTongs(player) && !Showcase.holdingRod(player),
                    "Tongs became usable before the rod finished holstering");
        });
        helper.runAfterDelay(drawTongs, () -> {
            BackpackTools.tick(player);
            helper.assertTrue(BackpackTools.hasTongs(player), "Tongs did not draw after the rod holstered");
            Showcase.start(player, rod);
        });
        helper.runAfterDelay(drawTongs + 1, () -> Showcase.start(player, net));
        int drawNet = drawTongs + BackpackTools.TONGS_HOLSTER_TICKS;
        helper.runAfterDelay(drawNet, () -> {
            BackpackTools.tick(player);
            helper.assertTrue(Showcase.holdingNet(player) && !Showcase.holdingRod(player),
                    "A rapid switch did not preserve only the last selection");
            BackpackTools.equip(player, tongs);
            BackpackTools.stow(player);
        });
        helper.runAfterDelay(drawNet + Showcase.STOW_TICKS, () -> {
            BackpackTools.tick(player);
            Showcase.tick(player);
            helper.assertTrue(!BackpackTools.hasTongs(player) && !Showcase.holdingNet(player),
                    "Selecting empty hand did not cancel the pending switch");
            float halfway = Showcase.amount(Showcase.DRAW_PHASE, 1, 0);
            helper.assertTrue(halfway > 0 && halfway < 1
                            && Showcase.amount(Showcase.STOW_PHASE, 0, halfway) == halfway
                            && Showcase.amount(Showcase.STOW_PHASE, Showcase.STOW_TICKS, halfway) == 0,
                    "Interrupting a draw caused the stow pose to jump");
            helper.getLevel().getServer().getPlayerList().remove(player);
            helper.succeed();
        });
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void aerialNet(GameTestHelper helper) {
        var world = helper.getLevel();
        var player = mockPlayer(helper);
        var floor = helper.absolutePos(new BlockPos(0, 8, 0));
        var origin = Vec3.atBottomCenterOf(floor);
        player.setNoGravity(true);
        player.setPos(origin);
        player.setYRot(-90);
        player.setXRot(0);
        var eye = player.getEyePosition();
        var meteor = Xbgd.METEOR.get().create(world);
        meteor.setPos(eye.add(2, -.16, 0));
        meteor.setDeltaMovement(-.03, 0, 0);
        world.addFreshEntity(meteor);
        var bug = ShoreSpecies.byId("bug_helena_morpho").entity.get().create(world);
        bug.setPos(eye.add(2.8, -.16, 0));
        bug.setNoAi(true);
        bug.setNoGravity(true);
        world.addFreshEntity(bug);
        var crab = Xbgd.CRAB.get().create(world);
        crab.setPos(eye.add(1, -.16, 0));
        world.addFreshEntity(crab);
        var east = new Vec3(1, 0, 0);
        bug.setPos(eye.add(.75, -.16, 0));
        helper.assertTrue(!ShoreCapture.reachable(player, bug) && ShoreCapture.findTarget(player) == crab,
                "Tongs considered a land insect instead of the crab behind it");
        bug.setPos(eye.add(2.8, -.16, 0));
        helper.assertTrue(NetCapture.target(player, east) == meteor && !NetCapture.canCatchLand(player, crab),
                "Net missed an aimed meteor or considered a coastal species");
        var obstruction = BlockPos.containing(eye.add(1, 0, 0));
        world.setBlockAndUpdate(obstruction, Blocks.STONE.defaultBlockState());
        helper.assertTrue(NetCapture.target(player, east) == null, "Net caught a target through stone");
        world.setBlockAndUpdate(obstruction, Blocks.AIR.defaultBlockState());
        var state = Xbgd.state(player);
        Xbgd.store(player, state, List.of(Xbgd.NET.get().getDefaultInstance()));
        int slot = Xbgd.backpack(player).entries().iterator().next().slot();
        Showcase.start(player, slot);
        helper.assertTrue(NetCapture.equipped(player), "Net was not equipped from the backpack");
        helper.assertTrue(!NetCapture.capture(player, meteor) && meteor.isAlive(), "Zero strength consumed a target");
        state = Xbgd.state(player);
        state.restore(100);
        Xbgd.commit(player, state);
        int strength = state.strength();
        helper.assertTrue(!NetCapture.capture(player, crab) && crab.isAlive()
                        && Xbgd.state(player).strength() == strength,
                "Net capture consumed a shoreline creature or charged strength");
        NetCapture.ready(player, true);
        NetCapture.start(player);
        player.setOnGround(true);
        for (int tick = 1; tick < NetCapture.STRIKE; tick++) helper.runAfterDelay(tick, () -> NetCapture.tick(player));
        helper.runAfterDelay(NetCapture.STRIKE - 1,
                () -> helper.assertTrue(meteor.isAlive(), "Net caught the meteor before the strike frame"));
        // An embedded test player does not receive the normal client connection tick.
        helper.runAfterDelay(NetCapture.STRIKE, () -> NetCapture.tick(player));
        helper.runAfterDelay(NetCapture.STRIKE + 1, () -> {
            helper.assertTrue(player.getY() == origin.y && player.getDeltaMovement().y == 0,
                    "The sweep launched the player");
            helper.assertTrue(!meteor.isAlive() && !NetCapture.capture(player, meteor),
                    "Server sweep missed its strike frame or allowed a duplicate catch");
            int stars = 0;
            for (var entry : Xbgd.backpack(player).entries())
                if (entry.stack().is(Xbgd.FLYING_STAR.get())) stars += entry.count();
            helper.assertTrue(meteor.getItem().is(Xbgd.FLYING_STAR.get()) && stars == 1,
                    "A netted meteor must give one intact flying star");
            player.setPos(origin);
            bug.setPos(origin.add(-1.5, 0, 0));
            bug.setOnGround(true);
            helper.assertTrue(NetCapture.target(player, east) == bug, "Insect at 1.5 blocks behind the player was ignored");
            bug.setPos(origin.add(-1.51 - bug.getBbWidth() / 2, 0, 0));
            helper.assertTrue(!NetCapture.capture(player, bug) && bug.isAlive(), "Captured beyond the 1.5-block net reach");
            bug.setPos(origin.add(-1, 0, 0));
        });
        var other = ShoreSpecies.byId("bug_sixbar_swordtail").entity.get().create(world);
        other.setNoAi(true);
        other.setNoGravity(true);
        other.setPos(origin.add(0, 0, 1.25));
        long first = NetCapture.END + 1L;
        long second = first + NetCapture.END + 1;
        helper.runAfterDelay(first, () -> {
            world.addFreshEntity(other);
            NetCapture.tick(player);
            NetCapture.ready(player, true);
            NetCapture.start(player);
            bug.setPos(origin.add(-3, 0, 0));
        });
        helper.runAfterDelay(first + NetCapture.STRIKE, () -> {
            NetCapture.tick(player);
            helper.assertTrue(bug.isAlive() && other.isAlive(), "Sweep caught an escaped target or switched targets");
            bug.setPos(origin.add(-1, 0, 0));
        });
        helper.runAfterDelay(second, () -> {
            NetCapture.tick(player);
            bug.setPos(eye.add(1.58, -.07, 0));
            helper.assertTrue(NetCapture.target(player, east) == bug, "Aimed flying insect was masked by another target");
            NetCapture.ready(player, true);
            NetCapture.start(player);
            bug.setPos(eye.add(1.9, -.07, 0));
        });
        helper.runAfterDelay(second + NetCapture.STRIKE, () -> {
            NetCapture.tick(player);
            helper.assertTrue(!bug.isAlive() && other.isAlive(), "One sweep did not capture exactly the nearest insect");
            int entries = 0;
            for (var entry : Xbgd.backpack(player).entries()) {
                if (entry.stack().is(Xbgd.NET.get())) continue;
                helper.assertTrue(entry.count() == 1, "Net duplicated an item in the backpack");
                entries++;
            }
            helper.assertTrue(entries == 2, "Net did not store both catch types");
            helper.assertTrue(CreatureClips.rotation("animation.insect_net.meteor", "net_arm", 1f / 3, 0)
                    < CreatureClips.rotation("animation.insect_net.air", "net_arm", 1f / 3, 0),
                    "Meteor sweep did not lift higher than the insect sweep");
            helper.assertTrue(CreatureClips.rotation("animation.insect_net.follow_through", "body", .46f, 0) >= 30
                            && CreatureClips.rotation("animation.insect_net.follow_through", "body", 1, 0) == 0,
                    "Sweep must follow through and recover");
            NetCapture.clear(player);
            world.getServer().getPlayerList().remove(player);
            helper.succeed();
        });
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void grasshopperHopsAndCoastInspects(GameTestHelper helper) {
        var world = helper.getLevel();
        var origin = helper.absolutePos(new BlockPos(0, 8, 0));
        var second = origin.east(3);
        for (int x = 0; x <= 3; x++) {
            world.setBlockAndUpdate(origin.east(x).below(), Blocks.GRASS_BLOCK.defaultBlockState());
            world.setBlockAndUpdate(origin.east(x).above(), Blocks.AIR.defaultBlockState());
        }
        world.setBlockAndUpdate(origin, GrassClump.BLOCK.get().defaultBlockState());
        world.setBlockAndUpdate(second, GrassClump.BLOCK.get().defaultBlockState());
        var grasshopper = ShoreSpecies.byId("bug_grasshopper").entity.get().create(world);
        grasshopper.setPos(Vec3.atBottomCenterOf(origin));
        grasshopper.setNoAi(true);
        grasshopper.setOnGround(true);
        var hop = new GrassHop(grasshopper);
        helper.assertTrue(hop.canUse(), "Nearby clump was not chosen");
        hop.start();
        for (int i = 0; i < GrassHop.DURATION; i++) {
            hop.tick();
            if (i == GrassHop.DURATION / 2) helper.assertTrue(grasshopper.getY() - origin.getY() > .8,
                    "Grasshopper did not arc above the grass");
        }
        hop.stop();
        helper.assertTrue(grasshopper.position().distanceToSqr(Vec3.atBottomCenterOf(second)) < .02,
                "Grasshopper did not land in the second clump");
        for (var species : ShoreSpecies.all()) {
            if (species.land()) continue;
            var journal = new net.minecraft.nbt.CompoundTag();
            helper.assertTrue(ShoreInspection.record(journal, species) != ShoreInspection.NONE
                            && ShoreInspection.record(journal, species) == ShoreInspection.NONE,
                    "First-catch inspection must be per species: " + species.id);
        }
        helper.succeed();
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void miscItemModels(GameTestHelper helper) throws java.io.IOException {
        var loader = CreatureGameTests.class;
        try (var stream = loader.getResourceAsStream("/xbgd-misc-models.json");
             var reader = new java.io.InputStreamReader(stream, java.nio.charset.StandardCharsets.UTF_8)) {
            for (var element : com.google.gson.JsonParser.parseReader(reader).getAsJsonArray()) {
                var row = element.getAsJsonObject();
                String id = row.get("id").getAsString();
                String asset = ModelNames.of(id);
                helper.assertTrue(net.minecraft.core.registries.BuiltInRegistries.ITEM.containsKey(Xbgd.id(id)),
                        "Unregistered miscellaneous item: " + id);
                try (var itemModel = loader.getResourceAsStream("/assets/xbgd/models/item/" + id + ".json");
                     var modelReader = new java.io.InputStreamReader(itemModel, java.nio.charset.StandardCharsets.UTF_8);
                     var skin = loader.getResourceAsStream("/assets/xbgd/textures/item/misc/" + asset + ".png")) {
                    var model = com.google.gson.JsonParser.parseReader(modelReader).getAsJsonObject();
                    var base = model.getAsJsonObject("base");
                    if (row.has("existing") || base.has("classic")) {
                        helper.assertTrue(base.has("detailed") && model.getAsJsonObject("perspectives").has("gui"),
                                "Item lost its prior model or GUI perspective: " + id);
                        base = base.getAsJsonObject("classic");
                    }
                    helper.assertTrue(base.get("parent").getAsString().equals("xbgd:item/misc/" + asset)
                                    && skin != null && skin.read() == 0x89,
                            "Missing classic model or PNG: " + id);
                }
            }
        }
        helper.succeed();
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void coastalConditions(GameTestHelper helper) {
        long summer = 24_000L * 28;
        var spring = List.of("spring");
        helper.assertTrue(ShoreSpecies.allowsSeason(spring, summer - 1)
                && !ShoreSpecies.allowsSeason(spring, summer)
                && ShoreSpecies.allowsSeason(spring, summer * 4), "Season rollover failed");
        helper.assertTrue(ShoreSpecies.allowsTime("day", 11_999)
                && !ShoreSpecies.allowsTime("day", 12_000), "Day-only creature appeared at night");
        helper.assertTrue(ShoreSpecies.allowsWeather("rain", Biome.Precipitation.RAIN, true)
                && !ShoreSpecies.allowsWeather("rain", Biome.Precipitation.RAIN, false)
                && !ShoreSpecies.allowsWeather("rain", Biome.Precipitation.SNOW, true),
                "Rain-only creature ignored biome precipitation");
        helper.assertTrue(CreatureClips.rotation("animation.creature.flight", "wing_left", .125f, 2) == 17,
                "Bedrock wing track did not interpolate");
        helper.assertTrue(CreatureClips.rotation("animation.shore.signal", "claw", .26f, 0) == -52
                        && CreatureClips.rotation("animation.shore.feign", "body", .5f, 0) == 24
                        && CreatureClips.rotation("animation.shore.feign", "body", 1.1f, 0) == 0,
                "Coastal Bedrock actions did not hit their key poses or stop");
        helper.succeed();
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty", timeoutTicks = 160)
    public static void scallopEscape(GameTestHelper helper) {
        shellEscape(helper, ShoreSpecies.byId("shore_purple_scallop"), 0, 265);
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty", timeoutTicks = 160)
    public static void smallestOysterEscape(GameTestHelper helper) {
        var oyster = ShoreSpecies.byId("shore_pearl_oyster");
        shellEscape(helper, oyster, oyster.min(), 273);
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty", timeoutTicks = 160)
    public static void largestOysterEscape(GameTestHelper helper) {
        var oyster = ShoreSpecies.byId("shore_pearl_oyster");
        shellEscape(helper, oyster, oyster.max(), 281);
    }

    // Keep ambient actions out of batches where approaching mock players can preempt them.
    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty", batch = "ambient_motion",
            timeoutTicks = 320)
    public static void wanderWithoutPlayers(GameTestHelper helper) {
        var level = helper.getLevel();
        var origin = helper.absolutePos(BlockPos.ZERO);
        var ids = List.of("bug_harvester_ant", "bug_helena_morpho", "shore_red_egg_crab",
                "shore_sea_urchin", "shore_pearl_oyster", "shore_purple_scallop", "shore_six_rayed_star",
                "shore_disk_abalone", "bug_grasshopper", "bug_blue_riverdamselfly");
        var mobs = new ShoreCrab[ids.size()];
        var previous = new Vec3[ids.size()];
        var travel = new double[ids.size()];
        for (int i = 0; i < ids.size(); i++) {
            var floor = new BlockPos((origin.getX() & ~15) + 8, 100 + i * 12, (origin.getZ() & ~15) + 8);
            for (var pos : BlockPos.betweenClosed(floor.offset(-7, 0, -7), floor.offset(7, 0, 7)))
                level.setBlockAndUpdate(pos, Blocks.SANDSTONE.defaultBlockState());
            var mob = ShoreSpecies.byId(ids.get(i)).entity.get().create(level);
            mobs[i] = mob;
            if (ids.get(i).equals("bug_blue_riverdamselfly")) {
                for (var pos : BlockPos.betweenClosed(floor.offset(-6, 0, -6), floor.offset(6, 0, 6))) {
                    level.setBlockAndUpdate(pos.below(), Blocks.SANDSTONE.defaultBlockState());
                    level.setBlockAndUpdate(pos, Blocks.WATER.defaultBlockState());
                }
                floor = floor.above();
            }
            previous[i] = Vec3.atBottomCenterOf(floor.above());
            mob.setPos(previous[i]);
            mob.setNoActionTime(150);
            level.addFreshEntity(mob);
        }
        helper.onEachTick(() -> {
            long tick = helper.getTick();
            for (int i = 0; i < ids.size(); i++) {
                var mob = mobs[i];
                mob.setNoActionTime(150);
                travel[i] += mob.position().subtract(previous[i]).horizontalDistance();
                previous[i] = mob.position();
                if (tick == 120 || tick == 290) {
                    helper.assertTrue(mob.isAlive() && !mob.isFleeing() && travel[i] > .4,
                            ids.get(i) + " stopped wandering at tick " + tick + ", distance " + travel[i]);
                    travel[i] = 0;
                }
                if (tick == 290) mob.discard();
            }
            if (tick == 290) helper.succeed();
        });
    }

    private static BlockPos coastalArena(GameTestHelper helper, int height, int depth, int width) {
        var world = helper.getLevel();
        var floor = helper.absolutePos(BlockPos.ZERO).atY(height);
        for (var pos : BlockPos.betweenClosed(floor.offset(-6, 0, -width), floor.offset(depth, 0, width)))
            world.setBlockAndUpdate(pos, Blocks.STONE.defaultBlockState());
        return floor;
    }

    private static ServerPlayer shoreWatcher(GameTestHelper helper, Vec3 start, double distance) {
        var player = mockPlayer(helper);
        player.setNoGravity(true);
        player.setPos(start.add(-distance, 0, 0));
        player.setYRot(-90);
        ShoreApproach.sample(player);
        return player;
    }

    private static void shellEscape(GameTestHelper helper, ShoreSpecies species, int size, int height) {
        var world = helper.getLevel();
        var floor = coastalArena(helper, height, 8, 2);
        var start = Vec3.atBottomCenterOf(floor.above());
        var player = shoreWatcher(helper, start, 2.5);
        var shell = species.entity.get().create(world);
        if (size > 0) {
            var data = new CompoundTag();
            data.putInt("size", size);
            shell.readAdditionalSaveData(data);
            helper.assertTrue(shell.sizeCm100() == size, "Wrong test size for " + species.id);
        }
        shell.setPos(start);
        world.addFreshEntity(shell);
        var wall = floor.west().above();
        helper.onEachTick(new Runnable() {
            private Vec3 escapeStart;
            private double height;
            private Vec3 early;

            @Override public void run() {
                long tick = helper.getTick();
                int age = (int) shell.shellEscapeAge(0);
                if (tick <= 16) {
                    String approach = tick <= 4 ? "stationary player" : tick <= 10 ? "sneaking player" : "player behind a wall";
                    helper.assertTrue(age < 0, species.id + " startled by a " + approach);
                    if (tick == 11) {
                        world.setBlockAndUpdate(wall, Blocks.STONE.defaultBlockState());
                        world.setBlockAndUpdate(wall.above(), Blocks.STONE.defaultBlockState());
                        player.setShiftKeyDown(false);
                        player.setPos(start.add(-2.6, 0, 0));
                    } else if (tick == 16) {
                        world.setBlockAndUpdate(wall, Blocks.AIR.defaultBlockState());
                        world.setBlockAndUpdate(wall.above(), Blocks.AIR.defaultBlockState());
                    } else if (tick > 4) {
                        player.setShiftKeyDown(tick <= 10);
                        player.setPos(player.position().add(.12, 0, 0));
                    }
                    ShoreApproach.sample(player);
                    return;
                }
                if (age < 0) {
                    helper.assertTrue(tick < 24, "Normal walking approach did not trigger " + species.id);
                    player.setPos(player.position().add(.14, 0, 0));
                    ShoreApproach.sample(player);
                    return;
                }
                if (escapeStart == null) escapeStart = shell.position();
                ShoreApproach.sample(player);
                height = Math.max(height, shell.getY() - start.y);
                if (age == ShellEscape.STARTLE_TICKS + 12) early = shell.position();
                if (age == ShellEscape.BOLT_TICKS) {
                    helper.assertTrue(height > .1 && early != null && shell.getX() > early.x + .5
                                    && shell.getX() > escapeStart.x + .8,
                            species.id + " did not keep hopping away from the stationary player");
                }
                if (age == ShellEscape.FADE_TICKS - 1) {
                    player.setPos(shell.position().add(-1.2, 0, 0));
                    helper.assertTrue(ShoreCapture.reachable(player, shell) && ShoreCapture.findTarget(player) == shell,
                            species.id + " became unreachable before fading");
                }
                if (age == ShellEscape.FADE_TICKS) {
                    helper.assertTrue(shell.isAlive() && !ShoreCapture.reachable(player, shell)
                                    && ShoreCapture.findTarget(player) != shell,
                            "Fading " + species.id + " remained a tongs target");
                }
                if (age == ShellEscape.END_TICKS - 1)
                    helper.assertTrue(shell.isAlive(), species.id + " was removed before the fade completed");
                if (age == ShellEscape.END_TICKS) {
                    helper.assertTrue(shell.isRemoved() && world.getEntity(shell.getUUID()) == null,
                            species.id + " remained in the world after the escape ended");
                    world.getServer().getPlayerList().remove(player);
                    helper.succeed();
                }
            }
        });
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty", timeoutTicks = 160)
    public static void redEggCrabFleesWithoutFading(GameTestHelper helper) {
        var world = helper.getLevel();
        var start = Vec3.atBottomCenterOf(coastalArena(helper, 289, 9, 4).above());
        var player = shoreWatcher(helper, start, 3.4);
        var crab = ShoreSpecies.byId("shore_red_egg_crab").entity.get().create(world);
        crab.setPos(start);
        world.addFreshEntity(crab);
        helper.onEachTick(new Runnable() {
            private long startledAt = -1;
            private double initialDistance;
            private double escapeDistance;

            @Override public void run() {
                long tick = helper.getTick();
                helper.assertTrue(crab.isAlive() && crab.shellEscapeAge(0) < 0, "Running crab started to fade");
                if (startledAt < 0 && !crab.isFleeing()) {
                    helper.assertTrue(tick < 24, "Walking approach did not startle the red egg crab");
                    if (tick > 5) player.setPos(player.position().add(.16, 0, 0));
                    ShoreApproach.sample(player);
                    return;
                }
                if (startledAt < 0) {
                    startledAt = tick;
                    initialDistance = crab.distanceTo(player);
                }
                ShoreApproach.sample(player);
                long age = tick - startledAt;
                if (crab.isFleeing()) escapeDistance = Math.max(escapeDistance, crab.distanceTo(player));
                if (age == 10) {
                    helper.assertTrue(crab.isFleeing() || escapeDistance >= 4.75,
                            "Crab stopped as soon as the player stopped approaching");
                }
                if (age == 36) {
                    helper.assertTrue(escapeDistance > initialDistance + 1.0,
                            "Crab did not run away from the now-stationary player");
                }
                if (age == ShellEscape.END_TICKS + 4) {
                    helper.assertTrue(world.getEntity(crab.getUUID()) == crab, "Crab was removed after fleeing");
                    crab.discard();
                    world.getServer().getPlayerList().remove(player);
                    helper.succeed();
                }
            }
        });
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty", timeoutTicks = 85)
    public static void tigerPrawnGuardsBeforeFleeing(GameTestHelper helper) {
        var world = helper.getLevel();
        var start = Vec3.atBottomCenterOf(coastalArena(helper, 297, 9, 4).above());
        var player = shoreWatcher(helper, start, 5.4);
        var prawn = ShoreSpecies.byId("shore_tiger_prawn").entity.get().create(world);
        prawn.setPos(start);
        world.addFreshEntity(prawn);
        helper.onEachTick(new Runnable() {
            private Vec3 guardPosition;
            private long guardStarted;
            private long retreatedAt = -1;
            private double retreatDistance;

            @Override public void run() {
                long tick = helper.getTick();
                helper.assertTrue(prawn.isAlive() && prawn.shellEscapeAge(0) < 0, "Tiger prawn started to fade");
                if (retreatedAt >= 0) {
                    if (prawn.distanceTo(player) > retreatDistance + .6) {
                        prawn.discard();
                        world.getServer().getPlayerList().remove(player);
                        helper.succeed();
                    } else {
                        helper.assertTrue(tick - retreatedAt < 25, "Tiger prawn did not move away");
                    }
                } else if (prawn.isFleeing()) {
                    helper.assertTrue(guardPosition != null && tick - guardStarted >= 8,
                            "Tiger prawn fled without first holding its ground");
                    helper.assertTrue(prawn.coastalGuardAge(0) < 0 && prawn.distanceTo(player) <= 1.9,
                            "Tiger prawn fled before the player entered close range");
                    retreatedAt = tick;
                    retreatDistance = prawn.distanceTo(player);
                } else if (guardPosition == null) {
                    if (prawn.coastalGuardAge(0) >= 0) {
                        helper.assertTrue(prawn.distanceTo(player) > 2 && prawn.distanceTo(player) <= 4.5,
                                "Tiger prawn did not enter guard at observation distance");
                        guardPosition = prawn.position();
                        guardStarted = tick;
                    } else {
                        helper.assertTrue(tick < 24, "Tiger prawn did not notice the approaching player");
                        if (tick > 4) player.setPos(player.position().add(.16, 0, 0));
                    }
                } else {
                    helper.assertTrue(tick - guardStarted < 34 && prawn.coastalGuardAge(0) >= 0
                                    && prawn.position().distanceToSqr(guardPosition) < .04,
                            "Tiger prawn did not hold position while watching the player");
                    if (tick - guardStarted >= 8) {
                        var step = prawn.position().subtract(player.position()).multiply(1, 0, 1).normalize().scale(.16);
                        player.setPos(player.position().add(step));
                    }
                }
                ShoreApproach.sample(player);
            }
        });
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void riverBanks(GameTestHelper helper) {
        var world = helper.getLevel();
        var lobster = ShoreSpecies.byId("shore_true_lobster");
        var clam = ShoreSpecies.byId("shore_purple_scallop");
        var hermit = ShoreSpecies.byId("shore_hermit_crab");
        var origin = helper.absolutePos(new BlockPos(0, 0, 0));
        for (int height : new int[] {world.getSeaLevel(), world.getSeaLevel() + 24}) {
            var bank = origin.atY(height);
            var water = bank.east(2).below();
            fillBiome(helper, water, "plains");
            world.setBlockAndUpdate(bank.below(), Blocks.STONE.defaultBlockState());
            world.setBlockAndUpdate(water, Blocks.WATER.defaultBlockState());
            helper.assertTrue(!lobster.canSpawn(world, bank), "Unmarked pond passed the river check");
            fillBiome(helper, water, height == world.getSeaLevel() ? "ocean" : "river");
            helper.assertTrue(lobster.canSpawn(world, bank), "Coast or high river bank was rejected");
            helper.assertTrue(!hermit.canSpawn(world, bank), "Sand specialist spawned on stone");
            if (height > world.getSeaLevel()) {
                var existing = new MobSpawnSettings.SpawnerData(lobster.entity.get(), 8, 1, 1);
                var event = new LevelEvent.PotentialSpawns(world, MobCategory.CREATURE, bank,
                        WeightedRandomList.create(existing));
                NeoForge.EVENT_BUS.post(event);
                var entries = event.getSpawnerDataList();
                helper.assertTrue(entries.stream().filter(entry -> entry.type == lobster.entity.get()).count() == 1
                                && entries.stream().anyMatch(entry -> entry.type == ShoreSpecies.byId("shore_sea_urchin").entity.get())
                                && entries.stream().noneMatch(entry -> entry.type == clam.entity.get()),
                        "River entries were duplicated, missing, or included an island exclusive");
                world.setBlockAndUpdate(bank.below(), Blocks.GRASS_BLOCK.defaultBlockState());
                helper.assertTrue(lobster.canSpawn(world, bank), "Generalist rejected a grassy bank");
            }
        }
        helper.succeed();
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty", batch = "ambient_motion", timeoutTicks = 55)
    public static void swimmingCrab(GameTestHelper helper) {
        var world = helper.getLevel();
        for (int x = -1; x <= 3; x++) for (int z = -1; z <= 3; z++) {
            world.setBlockAndUpdate(helper.absolutePos(new BlockPos(x, 0, z)), Blocks.STONE.defaultBlockState());
            world.setBlockAndUpdate(helper.absolutePos(new BlockPos(x, 1, z)), Blocks.WATER.defaultBlockState());
        }
        var crab = helper.spawn(ShoreSpecies.byId("shore_moon_crab").entity.get(), new Vec3(1.5, 1, 1.5));
        var start = crab.position();
        helper.runAfterDelay(10, () -> {
            helper.assertTrue(crab.coastalAction(0) >= 0
                            && crab.position().subtract(start).horizontalDistanceSqr() > .01,
                    "Swimming action did not move the crab");
            for (int x = -1; x <= 3; x++) for (int z = -1; z <= 3; z++)
                world.setBlockAndUpdate(helper.absolutePos(new BlockPos(x, 1, z)), Blocks.AIR.defaultBlockState());
        });
        helper.runAfterDelay(20, () -> {
            helper.assertTrue(crab.coastalAction(0) < 0, "Crab kept paddling after the water was removed");
            helper.succeed();
        });
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty", batch = "shore_exhaustion")
    public static void exhaustedTongs(GameTestHelper helper) {
        var player = shoreWatcher(helper, Vec3.atBottomCenterOf(helper.absolutePos(BlockPos.ZERO)), 0);
        var bag = Xbgd.backpack(player);
        bag.add(Xbgd.TONGS.get().getDefaultInstance());
        Xbgd.saveBackpack(player, bag);
        BackpackTools.equip(player, bag.entries().iterator().next().slot());
        helper.assertTrue(BackpackTools.hasTongs(player) && !Xbgd.state(player).canCatch(),
                "Fixture should hold the tongs with insufficient strength");

        ShoreCapture.input(player, MealNetwork.Action.READY, -1);
        long start = Exhaustion.startTick(player);
        helper.assertTrue(Exhaustion.active(player) && start == player.level().getGameTime()
                        && ShoreCapture.motion(player) == null,
                "Tongs started aiming instead of playing hunger feedback");
        helper.runAfterDelay(2, () -> {
            helper.assertTrue(!Exhaustion.canWork(player) && Exhaustion.startTick(player) == start,
                    "Holding the tool restarted hunger feedback");
            ShoreCapture.input(player, MealNetwork.Action.READY, -1);
            helper.assertTrue(Exhaustion.startTick(player) == start, "Tongs restarted hunger feedback during its lock");
            helper.assertTrue(player.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED) == 0
                            && player.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.JUMP_STRENGTH) == 0,
                    "Hunger feedback did not lock walking and jumping");
        });
        helper.runAfterDelay(Exhaustion.DURATION_TICKS + 4, () -> {
            helper.assertTrue(!Exhaustion.active(player) && BackpackTools.hasTongs(player),
                    "Hunger feedback did not end or unequipped the tongs");
            helper.assertTrue(player.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED) > 0
                            && player.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.JUMP_STRENGTH) > 0,
                    "Hunger feedback did not restore movement");
            ShoreCapture.input(player, MealNetwork.Action.READY, -1);
            helper.assertTrue(Exhaustion.active(player) && Exhaustion.startTick(player) > start,
                    "A fresh press after recovery did not restart hunger feedback");
            Exhaustion.clear(player);
            helper.getLevel().getServer().getPlayerList().remove(player);
            helper.succeed();
        });
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void floweringShrub(GameTestHelper helper) {
        var level = helper.getLevel();
        var soil = helper.absolutePos(new BlockPos(0, 1, 0));
        var pos = soil.above();
        var shrub = GrassClump.BLOCK.get().defaultBlockState();
        level.setBlockAndUpdate(soil, Blocks.GRASS_BLOCK.defaultBlockState());
        helper.assertTrue(PrecisionPlanting.seed(GrassClump.ITEM.get().getDefaultInstance()) && shrub.canSurvive(level, pos),
                "Shrub should be plantable on supported ground");
        level.setBlockAndUpdate(pos, shrub);
        level.removeBlock(soil, false);
        helper.assertTrue(level.isEmptyBlock(pos) && !shrub.canSurvive(level, pos), "Unsupported shrub stayed floating");
        helper.succeed();
    }

    private static void fillBiome(GameTestHelper helper, BlockPos pos, String biome) {
        var world = helper.getLevel();
        var source = world.getServer().createCommandSourceStack().withLevel(world).withSuppressedOutput();
        // Biome lookup can jitter into a neighboring quart cell.
        var from = pos.offset(-4, -4, -4);
        var to = pos.offset(4, 4, 4);
        world.getServer().getCommands().performPrefixedCommand(source,
                "fillbiome %d %d %d %d %d %d minecraft:%s".formatted(
                        from.getX(), from.getY(), from.getZ(), to.getX(), to.getY(), to.getZ(), biome));
        helper.assertTrue(world.getBiome(pos).is(net.minecraft.resources.ResourceLocation.withDefaultNamespace(biome)),
                "Could not set test water biome: " + biome);
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty", batch = "ambient_motion", timeoutTicks = 80)
    public static void treeCrawl(GameTestHelper helper) {
        var world = helper.getLevel();
        // Build around the vanilla empty template rather than relying on its dimensions.
        for (int x = -1; x <= 2; x++) for (int z = -1; z <= 1; z++) {
            world.setBlockAndUpdate(helper.absolutePos(new BlockPos(x, 0, z)), Blocks.STONE.defaultBlockState());
            for (int y = 1; y <= 4; y++)
                world.setBlockAndUpdate(helper.absolutePos(new BlockPos(x, y, z)), Blocks.AIR.defaultBlockState());
        }
        for (int y = 1; y <= 3; y++)
            world.setBlockAndUpdate(helper.absolutePos(new BlockPos(0, y, 0)), Blocks.OAK_LOG.defaultBlockState());
        var moth = helper.spawn(ShoreSpecies.byId("bug_silk_moth").entity.get(), new Vec3(1.45, 1, .5));
        double start = moth.getY();
        helper.runAfterDelay(35, () -> {
            helper.assertTrue(moth.trunkFace() != null && moth.getY() > start + .3,
                    "Moth never climbed the log face");
            for (int y = 1; y <= 3; y++)
                world.setBlockAndUpdate(helper.absolutePos(new BlockPos(0, y, 0)), Blocks.AIR.defaultBlockState());
        });
        helper.runAfterDelay(55, () -> {
            helper.assertTrue(moth.trunkFace() == null && moth.isNoGravity(),
                    "Moth must unperch and resume flying after the log is removed");
            helper.succeed();
        });
    }
}
