package xbgd;

import java.util.HashSet;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

final class CreatureSpawns {
    private static final int INTERVAL = 40, ATTEMPTS = 36, RADIUS = 40;
    static final int AQUATIC_TARGET = 7, LAND_TARGET = 10, SHORE_TARGET = 6;
    private static final int NEAR_FISH_TARGET = 3, NEAR_ATTEMPTS = 12, FISH_CHECKS = 5;
    private static final List<ShoreSpecies> LAND = ShoreSpecies.all().stream().filter(ShoreSpecies::land).toList();
    private static final List<ShoreSpecies> SHORE = ShoreSpecies.all().stream().filter(s -> !s.land()).toList();

    static void tick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !level.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)
                || level.dimension() != Level.OVERWORLD && !level.dimensionType().natural()) return;
        for (var player : level.players()) {
            if (player.isAlive() && !player.isSpectator() && !(player instanceof FakePlayer)
                    && Math.floorMod(level.getGameTime() + player.getId(), INTERVAL) == 0) {
                replenish(level, player.blockPosition());
                if (Math.floorMod(level.getGameTime() + player.getId(), 200) == 0)
                    BeachShell.scatter(level, player.blockPosition());
            }
        }
    }

    static void replenish(ServerLevel level, BlockPos origin) {
        var local = new AABB(origin).inflate(RADIUS, 18, RADIUS);
        var fish = level.getEntitiesOfClass(SurfaceFish.class, local, SurfaceFish::isAlive);
        int land = 0, shore = 0;
        for (var mob : level.getEntitiesOfClass(ShoreCrab.class, local, ShoreCrab::isAlive)) {
            var species = mob.species();
            if (species != null && species.land()) land++;
            else if (species != null && !mob.reefResident()) shore++;
        }
        if (fish.size() >= AQUATIC_TARGET && land >= LAND_TARGET && shore >= SHORE_TARGET) return;

        var random = level.getRandom();
        int aquatic = Math.min(2, AQUATIC_TARGET - fish.size());
        int nearby = 0, fishChecks = 0;
        if (aquatic > 0) {
            for (var mob : fish) if (mob.blockPosition().closerThan(origin, Fishing.REACH)) nearby++;
        }
        BlockPos lastFish = null;
        int terrestrial = Math.min(3, LAND_TARGET - land), bank = Math.min(2, SHORE_TARGET - shore);
        var checkedBanks = new HashSet<BlockPos>();
        for (int i = 0; i < ATTEMPTS && (aquatic > 0 || terrestrial > 0 || bank > 0); i++) {
            // Spend part of the existing sample budget within casting distance of the bank.
            int x, z;
            if (aquatic > 0 && nearby < NEAR_FISH_TARGET && i < NEAR_ATTEMPTS) {
                double angle = random.nextDouble() * Math.PI * 2;
                double distance = net.minecraft.util.Mth.nextDouble(random, 9, Fishing.REACH - 1);
                x = origin.getX() + (int) Math.round(Math.cos(angle) * distance);
                z = origin.getZ() + (int) Math.round(Math.sin(angle) * distance);
            } else {
                x = origin.getX() + random.nextInt(2 * RADIUS + 1) - RADIUS;
                z = origin.getZ() + random.nextInt(2 * RADIUS + 1) - RADIUS;
            }
            var surface = surface(level, origin, x, z);
            if (surface == null) continue;
            var below = surface.below();
            if (level.getFluidState(below).is(FluidTags.WATER)) {
                if (aquatic > 0 && (lastFish == null || !lastFish.closerThan(below, 3))
                        && separated(fish, below)) {
                    if (spawnFish(level, below)) {
                        lastFish = below;
                        if (below.closerThan(origin, Fishing.REACH)) nearby++;
                        aquatic--;
                    }
                    if (++fishChecks >= FISH_CHECKS) aquatic = 0;
                }
                if (bank > 0 && (FishHabitat.salt(level.getBiome(below)) || FishHabitat.river(level.getBiome(below)))) {
                    int first = random.nextInt(4);
                    for (int turn = 0; turn < 4; turn++) {
                        var side = Direction.from2DDataValue((first + turn) & 3);
                        var edge = bankAlong(level, origin, surface, side);
                        if (edge != null && checkedBanks.add(edge) && spawnShore(level, edge)) {
                            bank--;
                            break;
                        }
                    }
                }
            } else {
                if (bank > 0 && checkedBanks.add(surface) && spawnShore(level, surface)) bank--;
                else if (terrestrial > 0 && spawnLand(level, surface)) terrestrial--;
            }
        }
    }

    private static BlockPos surface(ServerLevel level, BlockPos origin, int x, int z) {
        if (Math.abs(x - origin.getX()) > RADIUS || Math.abs(z - origin.getZ()) > RADIUS) return null;
        var column = new BlockPos(x, origin.getY(), z);
        if (!level.hasChunkAt(column) || !level.isPositionEntityTicking(column)) return null;
        var surface = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, column);
        return Math.abs(surface.getY() - origin.getY()) <= 18 && level.getWorldBorder().isWithinBounds(surface)
                ? surface : null;
    }

    private static BlockPos bankAlong(ServerLevel level, BlockPos origin, BlockPos water, Direction side) {
        for (int distance = 1; distance <= 6; distance++) {
            var pos = surface(level, origin, water.getX() + distance * side.getStepX(),
                    water.getZ() + distance * side.getStepZ());
            if (pos == null) break;
            if (!level.getFluidState(pos.below()).is(FluidTags.WATER)) return pos;
        }
        return null;
    }

    private static boolean separated(List<SurfaceFish> fish, BlockPos water) {
        for (var mob : fish) if (mob.blockPosition().closerThan(water, 3)) return false;
        return true;
    }

    private static boolean spawnFish(ServerLevel level, BlockPos water) {
        if (!SurfaceFish.surfaceWater(level, water) || !AquaticSpawns.openWater(level, water)) return false;
        var habitat = FishHabitat.at(level, water);
        var types = List.<EntityType<? extends SurfaceFish>>of(Xbgd.SCHOOL.get(), Xbgd.MEDIUM_FISH.get(), Xbgd.LARGE_FISH.get());
        int[] weights = {5, 5, 2};
        int total = 0;
        for (int i = 0; i < weights.length; i++) {
            if (!AquaticSpawns.hasSpecies(types.get(i), habitat)) weights[i] = 0;
            total += weights[i];
        }
        if (total == 0) return false;
        int pick = level.getRandom().nextInt(total);
        for (int i = 0; i < weights.length; i++) {
            pick -= weights[i];
            if (pick < 0) return spawn(level, water, types.get(i), .25);
        }
        return false;
    }

    private static boolean spawnShore(ServerLevel level, BlockPos pos) {
        var bank = ShoreSpecies.bank(level, pos);
        return bank.present() && spawnSpecies(level, pos, SHORE, s -> s.canSpawnOnBank(level, pos, bank));
    }

    private static boolean spawnLand(ServerLevel level, BlockPos pos) {
        return spawnSpecies(level, pos, LAND, s -> s.canSpawn(level, pos));
    }

    private static boolean spawnSpecies(ServerLevel level, BlockPos pos, List<ShoreSpecies> species,
                                        java.util.function.Predicate<ShoreSpecies> allowed) {
        ShoreSpecies selected = null;
        int total = 0;
        for (var candidate : species) {
            if (!allowed.test(candidate)) continue;
            int weight = candidate.quality >= 4 ? 2 : candidate.quality >= 2 ? 6 : 12;
            total += weight;
            if (level.getRandom().nextInt(total) < weight) selected = candidate;
        }
        return selected != null && spawn(level, pos, selected.entity.get(), 0);
    }

    private static boolean spawn(ServerLevel level, BlockPos pos, EntityType<? extends Mob> type, double offsetY) {
        if (level.getNearestPlayer(pos.getX() + .5, pos.getY(), pos.getZ() + .5, 8, false) != null) return false;
        var reason = MobSpawnType.NATURAL;
        if (!EventHooks.checkSpawnPlacements(type, level, reason, pos, level.getRandom(), true)) return false;
        var mob = type.create(level);
        if (mob == null) return false;
        mob.moveTo(Vec3.atBottomCenterOf(pos).add(0, offsetY, 0), level.getRandom().nextFloat() * 360, 0);
        if (!level.noCollision(mob) || !EventHooks.checkSpawnPosition(mob, level, reason)) return false;
        EventHooks.finalizeMobSpawn(mob, level, level.getCurrentDifficultyAt(pos), reason, null);
        return level.addFreshEntity(mob);
    }
}
