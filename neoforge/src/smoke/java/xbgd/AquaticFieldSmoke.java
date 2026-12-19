package xbgd;

import com.mojang.logging.LogUtils;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

final class AquaticFieldSmoke {
    private record Site(String label, ResourceKey<Biome> biome, String habitat, long time) {}
    private static final List<Site> SITES = List.of(
            new Site("river-day", Biomes.RIVER, "river", 6000),
            new Site("swamp-lake-day", Biomes.SWAMP, "lowland_lake", 6000),
            new Site("ocean-night", Biomes.BEACH, "coast", 18000));
    private enum Step { LOCATE, SCAN, POSITION, AIM, CAST, BITE, REEL, RESULT }
    private static Step step;
    private static int index, age, attempts, fishId, castTick, biteTicks;
    private static boolean struggled, pulling, scanSeen;
    private static CompletableFuture<BlockPos> travel;
    private static AquaticCatalog expected;
    private static Map<String, Long> before;
    private static BlockPos origin;
    private record Target(SurfaceFish fish, Vec3 bank) {}

    static void start(Minecraft mc) {
        index = 0;
        origin = mc.player.blockPosition();
        onServer(mc, player -> {
            player.getPersistentData().putBoolean(Fishing.SEEN, true);
            player.getPersistentData().putBoolean(Fishing.SKIP_INSPECT, true);
            var bag = Xbgd.backpack(player);
            bag.add(new ItemStack(Xbgd.ROD.get()));
            Xbgd.saveBackpack(player, bag);
            var meals = Xbgd.state(player);
            meals.setCapacity(30, true);
            Xbgd.commit(player, meals);
            Showcase.start(player, bag.entries().iterator().next().slot());
            player.getAbilities().flying = true;
            player.onUpdateAbilities();
            player.serverLevel().getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, player.server);
            return null;
        });
        locate(mc);
    }

    private static void locate(Minecraft mc) {
        Site site = SITES.get(index);
        travel = onServer(mc, p -> {
            var world = p.serverLevel();
            var found = world.findClosestBiome3d(biome -> biome.is(site.biome), origin, 12_000, 32, 64);
            if (found == null) throw failure("No biome " + site.biome.location());
            var pos = found.getFirst();
            world.setDayTime(site.time);
            world.setWeatherParameters(60000, 0, false, false);
            p.connection.teleport(pos.getX() + .5, world.getSeaLevel() + 8, pos.getZ() + .5, 0, 26);
            return pos;
        });
        attempts = 0;
        scanSeen = false;
        go(Step.LOCATE);
    }

    static void tick(Minecraft mc) {
        if (mc.player == null || mc.level == null || index >= SITES.size()) return;
        age++;
        var site = SITES.get(index);
        switch (step) {
            case LOCATE -> {
                if (travel.isDone()) {
                    LogUtils.getLogger().info("AQUATIC FIELD {} teleported to biome {}, {}", site.label, site.biome.location(), travel.join());
                    go(Step.SCAN);
                } else if (age > 1800) throw failure("Biome locate timed out");
            }
            case SCAN -> {
                if (age > 1300) throw failure("No eligible natural fish found near biome; any natural fish seen=" + scanSeen);
                if (age < 25 || age % 5 != 0 || !ClientShowcase.holdingRod(mc.player)) return;
                var fish = mc.level.getEntitiesOfClass(SurfaceFish.class, mc.player.getBoundingBox().inflate(100, 28, 100),
                        f -> f.isAlive() && f.isInWater() && species(f) != null);
                scanSeen |= !fish.isEmpty();
                var target = fish.stream().filter(f -> {
                    var water = FishHabitat.at(mc.level, f.blockPosition());
                    var data = FishObservations.of(species(f).id());
                    return water.habitat().equals(site.habitat) && water.permits(species(f))
                            && (site.time < 12000 || age > 500 || (data != null && "night".equals(data.time())));
                }).sorted(Comparator.comparingDouble(mc.player::distanceToSqr))
                        .map(f -> new Target(f, bank(mc, f))).filter(candidate -> candidate.bank != null)
                        .findFirst().orElse(null);
                if (target == null) return;
                fishId = target.fish.getId();
                var at = target.bank;
                attempts++;
                travel = onServer(mc, p -> {
                    p.getAbilities().flying = false;
                    p.onUpdateAbilities();
                    p.connection.teleport(at.x, at.y, at.z, 0, 38);
                    return BlockPos.containing(at);
                });
                LogUtils.getLogger().info("AQUATIC FIELD {} natural {} at {} type {}, {} natural fish in range, bank {}",
                        site.label, species(target.fish).id(), target.fish.blockPosition(),
                        target.fish.getType().getDescriptionId(), fish.size(), at);
                go(Step.POSITION);
            }
            case POSITION -> { if (age >= 6 && travel.isDone()) go(Step.AIM); }
            case AIM -> {
                if (age > 120 || !(mc.level.getEntity(fishId) instanceof SurfaceFish f)) {
                    retry(mc, "could not aim at natural fish");
                    return;
                }
                var target = f.getPosition(1).add(0, .45, 0);
                var delta = target.subtract(mc.player.getEyePosition());
                mc.player.setYRot((float)Math.toDegrees(Math.atan2(-delta.x, delta.z)));
                mc.player.setXRot((float)Math.toDegrees(Math.atan2(-delta.y, delta.horizontalDistance())));
                var hit = ClientFishing.aim();
                if (ClientFishing.aimTarget(hit) != FishingAimRender.Target.FISH) return;
                var aimed = Fishing.target(mc.level, hit.getLocation());
                if (!(aimed instanceof SurfaceFish natural) || species(natural) == null) return;
                var water = FishHabitat.at(mc.level, BlockPos.containing(hit.getLocation().add(0, -.035, 0)));
                if (!water.habitat().equals(site.habitat) || !water.permits(species(natural))) return;
                before = inventory();
                expected = species(natural);
                biteTicks = 0;
                struggled = false;
                pulling = false;
                castTick = mc.player.tickCount;
                mc.options.keyAttack.setDown(true);
                go(Step.CAST);
            }
            case CAST -> {
                if (age == 1) mc.options.keyAttack.setDown(false);
                if (ClientFishing.phase == ClientFishing.Phase.WAIT) {
                    screenshot(mc, site.label + "-cast");
                    go(Step.BITE);
                } else if (age > 25) retry(mc, "cast did not land");
            }
            case BITE -> {
                if (ClientFishing.phase == ClientFishing.Phase.BITE) {
                    biteTicks = mc.player.tickCount - castTick;
                    screenshot(mc, site.label + "-bite");
                    mc.options.keyAttack.setDown(true);
                    pulling = true;
                    go(Step.REEL);
                } else if (!ClientFishing.active() || ClientFishing.phase == ClientFishing.Phase.RETURN || age > 260)
                    retry(mc, "no bite: phase=" + ClientFishing.phase + " outcome=" + ClientFishing.outcome
                            + " after " + age + " ticks at " + mc.player.blockPosition());
            }
            case REEL -> {
                if (ClientFishing.phase == ClientFishing.Phase.REEL) {
                    struggled = true;
                    if (pulling && ClientFishing.tension >= 52) pulling = false;
                    else if (!pulling && ClientFishing.tension <= 12) pulling = true;
                    mc.options.keyAttack.setDown(pulling);
                } else if (ClientFishing.phase == ClientFishing.Phase.RETURN) {
                    mc.options.keyAttack.setDown(false);
                    if (ClientFishing.outcome != ClientFishing.Return.CAUGHT) throw failure("Fish escaped: " + ClientFishing.outcome);
                    go(Step.RESULT);
                } else if (age > 240) throw failure("Reel timed out");
            }
            case RESULT -> {
                if (age == 12) screenshot(mc, site.label + "-catch");
                if (age < 58) return;
                var after = inventory();
                long gained = after.values().stream().mapToLong(Long::longValue).sum()
                        - before.values().stream().mapToLong(Long::longValue).sum();
                if (gained != 1 || after.getOrDefault(expected.id(), 0L) != before.getOrDefault(expected.id(), 0L) + 1)
                    throw failure("Wrong catch, expected " + expected.id() + "; before=" + before + "; after=" + after);
                LogUtils.getLogger().info("AQUATIC FIELD PASS {}: {} ({}), bite {} ticks, reeled={}, gained=1",
                        site.label, expected.stack().getHoverName().getString(), expected.id(), biteTicks, struggled);
                if (++index == SITES.size()) {
                    LogUtils.getLogger().info("AQUATIC FIELD ALL PASSED");
                    mc.stop();
                } else locate(mc);
            }
        }
    }

    private static void retry(Minecraft mc, String reason) {
        mc.options.keyAttack.setDown(false);
        if (ClientFishing.active()) MealNetwork.send(MealNetwork.Action.ROD_CANCEL, 0);
        if (attempts >= 5) throw failure(reason);
        LogUtils.getLogger().warn("AQUATIC FIELD {} retry {}: {}", SITES.get(index).label, attempts, reason);
        go(Step.SCAN);
    }

    private static AquaticCatalog species(SurfaceFish fish) {
        var tag = new CompoundTag();
        fish.addAdditionalSaveData(tag);
        return AquaticCatalog.byId(tag.getString("xbgd_aquatic_species"));
    }

    private static Vec3 bank(Minecraft mc, SurfaceFish fish) {
        var level = mc.level;
        var water = fish.blockPosition();
        if (level.getFluidState(water.above()).is(net.minecraft.tags.FluidTags.WATER)) water = water.above();
        if (!SurfaceFish.surfaceWater(level, water)) return null;
        var surface = new Vec3(fish.getX(), water.getY() + level.getFluidState(water).getHeight(level, water), fish.getZ());
        double distance = 11 * 11;
        Vec3 best = null;
        for (var feet : BlockPos.betweenClosed(water.offset(-10, 0, -10), water.offset(10, 3, 10))) {
            var stand = Vec3.atBottomCenterOf(feet);
            double dist = stand.distanceToSqr(surface);
            if (dist >= distance || dist < 2.5 || !level.hasChunkAt(feet)
                    || !level.getBlockState(feet.below()).isFaceSturdy(level, feet.below(), net.minecraft.core.Direction.UP)
                    || !level.getFluidState(feet).isEmpty()
                    || !level.getBlockState(feet).getCollisionShape(level, feet).isEmpty()
                    || !level.getBlockState(feet.above()).getCollisionShape(level, feet.above()).isEmpty()) continue;
            var hit = level.clip(new ClipContext(stand.add(0, 1.62, 0), surface.add(0, .04, 0),
                    ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player));
            if (hit.getType() != HitResult.Type.MISS) continue;
            best = stand;
            distance = dist;
        }
        return best;
    }

    private static Map<String, Long> inventory() {
        var counts = new HashMap<String, Long>();
        for (var entry : MealNetwork.clientBackpack.entries()) {
            var fish = AquaticCatalog.of(entry.stack());
            if (fish != null) counts.merge(fish.id(), entry.count(), Long::sum);
        }
        return counts;
    }

    private static <T> CompletableFuture<T> onServer(Minecraft mc, Function<ServerPlayer, T> task) {
        var server = mc.getSingleplayerServer();
        var player = mc.player.getUUID();
        return server.submit(() -> task.apply(server.getPlayerList().getPlayer(player)));
    }

    private static IllegalStateException failure(String reason) {
        return new IllegalStateException("AQUATIC FIELD " + SITES.get(index).label + " " + step + ": " + reason);
    }

    private static void go(Step next) { step = next; age = 0; }

    private static void screenshot(Minecraft mc, String name) {
        Screenshot.grab(mc.gameDirectory, "field-" + name + ".png", mc.getMainRenderTarget(), message -> {});
    }
}
