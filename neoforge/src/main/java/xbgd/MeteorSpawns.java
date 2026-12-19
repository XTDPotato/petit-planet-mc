package xbgd;

import java.util.function.BooleanSupplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

final class MeteorSpawns extends SavedData {
    private static final int DAY_TICKS = 24_000;
    private static final int DAYLIGHT_TICKS = 12_000;
    private static final int RETRY_TICKS = 40;
    static final int SOLO_GAP_TICKS = 600;
    private static final int EXTRA_PLAYER_TICKS = DAYLIGHT_TICKS / 3;
    private static final double SPAWN_RADIUS = 12, PASS_RADIUS = 2.25;
    private static final double MIN_DISTANCE = 10, CLEARANCE = 1.75, EXCLUSION_RADIUS = 16;
    private static final Factory<MeteorSpawns> FACTORY = new Factory<>(
            MeteorSpawns::new, (tag, registries) -> new MeteorSpawns(tag));
    private long day = Long.MIN_VALUE;
    private int[] arrivals = new int[0];
    private int spawned;
    private long nextSpawn;
    private int daylightChecked, bonusTicks;

    MeteorSpawns() {}

    MeteorSpawns(CompoundTag tag) {
        day = tag.getLong("Day");
        arrivals = tag.getIntArray("Arrivals");
        spawned = tag.getInt("Spawned");
        nextSpawn = tag.getLong("NextBatch");
        daylightChecked = tag.getInt("DaylightChecked");
        bonusTicks = tag.contains("BonusTicks") ? tag.getInt("BonusTicks") : EXTRA_PLAYER_TICKS / 2;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putLong("Day", day);
        tag.putIntArray("Arrivals", arrivals);
        tag.putInt("Spawned", spawned);
        tag.putLong("NextBatch", nextSpawn);
        tag.putInt("DaylightChecked", daylightChecked);
        tag.putInt("BonusTicks", bonusTicks);
        return tag;
    }

    static void tick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level) || level.dimension() != Level.OVERWORLD
                || level.getGameTime() % RETRY_TICKS != 0) return;
        int players = 0;
        for (var player : level.players()) if (eligible(player)) players++;
        if (players == 0) return;
        var schedule = level.getDataStorage().computeIfAbsent(FACTORY, "xbgd_meteor_spawns");
        schedule.trySpawn(level.getDayTime(), level.getGameTime(), players, level.getRandom(), () -> spawnNearPlayer(level));
    }

    int trySpawn(long dayTime, long gameTime, int players, RandomSource random, BooleanSupplier spawn) {
        long today = Math.floorDiv(dayTime, DAY_TICKS);
        if (players <= 0 || today < day) return 0;
        int time = Math.floorMod(dayTime, DAY_TICKS);
        int daylight = Math.min(time, DAYLIGHT_TICKS);
        if (today > day) {
            day = today;
            spawned = 0;
            daylightChecked = daylight;
            bonusTicks = EXTRA_PLAYER_TICKS / 2;
            arrivals = new int[5 + random.nextInt(4)];
            // Schedule before ordinary sleep can skip the night. Missed slots can still retry at night.
            for (int i = 0; i < arrivals.length; i++) {
                int start = i * DAYLIGHT_TICKS / arrivals.length;
                int end = (i + 1) * DAYLIGHT_TICKS / arrivals.length;
                arrivals[i] = start + random.nextInt(end - start - SOLO_GAP_TICKS);
            }
            setDirty();
        }
        // Count only observed daylight. A late join or clock jump cannot grant a whole day's bonus.
        if (daylight > daylightChecked) {
            int elapsed = Math.min(RETRY_TICKS, daylight - daylightChecked);
            daylightChecked = daylight;
            if (players > 1) {
                bonusTicks = Math.min(2 * EXTRA_PLAYER_TICKS, bonusTicks + elapsed * (players - 1));
                setDirty();
            }
        }
        if (gameTime < nextSpawn) return 0;
        boolean regular = spawned < arrivals.length && time >= arrivals[spawned];
        if (!regular && bonusTicks < EXTRA_PLAYER_TICKS) return 0;
        if (!spawn.getAsBoolean()) return 0;
        if (regular) spawned++;
        else bonusTicks -= EXTRA_PLAYER_TICKS;
        nextSpawn = gameTime + Math.max(2 * RETRY_TICKS, SOLO_GAP_TICKS / players);
        setDirty();
        return 1;
    }

    private static boolean eligible(ServerPlayer player) {
        return player.isAlive() && !player.isSpectator() && !(player instanceof FakePlayer);
    }

    // Check the entire planned pass. Players can still deliberately run up with a net.
    static boolean clearPass(Vec3 start, Vec3 velocity, Vec3 player) {
        double x = player.x - start.x, z = player.z - start.z;
        if (x*x + z*z < MIN_DISTANCE * MIN_DISTANCE) return false;
        double t = Math.clamp((x*velocity.x + z*velocity.z) / velocity.horizontalDistanceSqr(),
                0, FlyingMeteor.FLIGHT_TICKS);
        x -= velocity.x * t;
        z -= velocity.z * t;
        return x*x + z*z >= CLEARANCE * CLEARANCE;
    }

    private static boolean clearOfPlayers(ServerLevel level, Vec3 start, Vec3 velocity) {
        for (var other : level.players()) {
            if (eligible(other) && !clearPass(start, velocity, other.position())) return false;
        }
        return true;
    }

    private static boolean spawnNearPlayer(ServerLevel level) {
        var players = level.players();
        if (players.isEmpty()) return false;
        int first = level.getRandom().nextInt(players.size());
        int attempts = 0;
        for (int i = 0; i < players.size() && attempts < 4; i++) {
            var player = players.get((first + i) % players.size());
            if (!eligible(player)) continue;
            attempts++;
            if (spawnNear(player)) return true;
        }
        return false;
    }

    static boolean spawnNear(ServerPlayer player) {
        var level = player.serverLevel();
        if (level.dimension() != Level.OVERWORLD || !level.getEntitiesOfClass(FlyingMeteor.class,
                player.getBoundingBox().inflate(EXCLUSION_RADIUS, 4, EXCLUSION_RADIUS), FlyingMeteor::isAlive).isEmpty()) return false;
        var random = level.getRandom();
        var eye = player.getEyePosition();
        for (int attempt = 0; attempt < 8; attempt++) {
            double angle = random.nextDouble() * Math.TAU;
            var radial = new Vec3(Math.cos(angle), 0, Math.sin(angle));
            var column = BlockPos.containing(eye.add(radial.scale(SPAWN_RADIUS)));
            if (!level.hasChunkAt(column)) continue;
            var center = Vec3.atCenterOf(column);
            var inward = eye.subtract(center).multiply(1, 0, 1);
            // Skim within net reach of the player's current position without tracking them.
            double side = (random.nextBoolean() ? 1 : -1) * PASS_RADIUS / inward.length();
            var direction = inward.normalize();
            var velocity = direction.scale(Math.sqrt(1 - side * side))
                    .add(-direction.z * side, 0, direction.x * side).scale(.105);
            if (!clearOfPlayers(level, center, velocity)) continue;
            int surface = level.getHeight(Heightmap.Types.WORLD_SURFACE, column.getX(), column.getZ());
            double height = FlyingMeteor.flightHeight(level, column.getX() + .5, column.getZ() + .5, surface + .75);
            if (!Double.isFinite(height) || Math.abs(height - player.getY() - 1) > 2
                    || height + 1 >= level.getMaxBuildHeight()) continue;
            var start = new Vec3(column.getX() + .5, height, column.getZ() + .5);
            if (!level.canSeeSky(BlockPos.containing(start))) continue;
            var meteor = Xbgd.METEOR.get().create(level);
            if (meteor == null) return false;
            meteor.setPos(start);
            if (!level.noCollision(meteor) || level.containsAnyLiquid(meteor.getBoundingBox())) continue;
            if (!meteor.canPassNear(eye, velocity)) continue;
            meteor.setDeltaMovement(velocity);
            if (level.addFreshEntity(meteor)) return true;
        }
        return false;
    }
}
