package xbgd;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import org.joml.Vector3f;

final class MoundFalls extends SavedData {
    private static final int DAY_TICKS = 24_000, FLIGHT = 18;
    private static final Factory<MoundFalls> FACTORY = new Factory<>(MoundFalls::new, MoundFalls::load);
    private static final DustParticleOptions GLOW = new DustParticleOptions(new Vector3f(.49f, .79f, 1), 1.35f);
    private long day = Long.MIN_VALUE;
    private int landed;
    private int[] times = {};
    private Fall fall;
    private record Fall(BlockPos pos, Vec3 offset, long start) {}

    private static MoundFalls load(CompoundTag tag, HolderLookup.Provider registries) {
        var result = new MoundFalls();
        result.day = tag.contains("Day") ? tag.getLong("Day") : Long.MIN_VALUE;
        result.landed = tag.getInt("Landed");
        result.times = tag.getIntArray("Times");
        return result;
    }

    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putLong("Day", day);
        tag.putInt("Landed", landed);
        tag.putIntArray("Times", times);
        return tag;
    }

    static void tick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level) || level.dimension() != Level.OVERWORLD) return;
        level.getDataStorage().computeIfAbsent(FACTORY, "xbgd_mound_falls").tick(level);
    }

    private void tick(ServerLevel level) {
        long now = level.getGameTime();
        long today = Math.floorDiv(level.getDayTime(), DAY_TICKS);
        if (today > day) {
            day = today;
            landed = 0;
            fall = null;
            var random = level.getRandom();
            int first = 200 + random.nextInt(4900);
            times = random.nextInt(4) == 0 ? new int[] {first, 5300 + random.nextInt(5400)} : new int[] {first};
            setDirty();
        }
        if (today < day) return;
        if (fall != null) {
            animate(level, now);
        } else if (landed < times.length && now % 60 == 0 && Math.floorMod(level.getDayTime(), DAY_TICKS) >= times[landed]) {
            fall = chooseFall(level, now);
        }
    }

    static boolean exposedGrass(ServerLevel level, BlockPos pos) {
        return level.hasChunkAt(pos) && level.getWorldBorder().isWithinBounds(pos)
                && pos.getY() <= level.getMaxBuildHeight() - 10
                && level.getHeight(Heightmap.Types.WORLD_SURFACE, pos.getX(), pos.getZ()) == pos.getY()
                && level.getBlockState(pos.below()).is(Blocks.GRASS_BLOCK) && level.isEmptyBlock(pos);
    }

    private static Fall chooseFall(ServerLevel level, long now) {
        var random = level.getRandom();
        var players = level.players();
        if (players.isEmpty()) return null;
        int first = random.nextInt(players.size());
        for (int i = 0; i < players.size(); i++) {
            var player = players.get((first + i) % players.size());
            if (!player.isAlive() || player.isSpectator() || player instanceof FakePlayer) continue;
            for (int attempt = 0; attempt < 16; attempt++) {
                double angle = random.nextDouble() * Math.TAU;
                double distance = 7 + random.nextDouble() * 12;
                int x = (int)Math.floor(player.getX() + Math.cos(angle) * distance);
                int z = (int)Math.floor(player.getZ() + Math.sin(angle) * distance);
                if (!level.hasChunkAt(new BlockPos(x, player.getBlockY(), z))) continue;
                int y = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
                var pos = new BlockPos(x, y, z);
                if (Math.abs(y - player.getY()) > 7 || !exposedGrass(level, pos) || nearbyMound(level, pos)) continue;
                double heading = random.nextDouble() * Math.TAU;
                return new Fall(pos, new Vec3(Math.cos(heading) * 5.5, 9, Math.sin(heading) * 5.5), now);
            }
        }
        return null;
    }

    private static boolean nearbyMound(ServerLevel level, BlockPos center) {
        for (var pos : BlockPos.betweenClosed(center.offset(-4, -2, -4), center.offset(4, 2, 4))) {
            if (level.hasChunkAt(pos) && level.getBlockState(pos).is(ShovelGround.MOUND.get())) return true;
        }
        return false;
    }

    private void animate(ServerLevel level, long now) {
        var pos = fall.pos();
        if (!exposedGrass(level, pos)) {
            fall = null;
            return;
        }
        var point = Vec3.atBottomCenterOf(pos).add(0, .17, 0);
        long age = now - fall.start();
        if (age >= FLIGHT) {
            fall = null;
            if (!level.setBlockAndUpdate(pos, ShovelGround.MOUND.get().defaultBlockState())) return;
            landed++;
            setDirty();
            level.sendParticles(ParticleTypes.FLASH, point.x, point.y, point.z, 1, 0, 0, 0, 0);
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK, point.x, point.y, point.z, 24, .24, .14, .24, .16);
            level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, point.x, point.y, point.z, 5, .19, .07, .19, .025);
            level.playSound(null, pos, SoundEvents.FIREWORK_ROCKET_BLAST, SoundSource.BLOCKS, .65f, .67f);
            return;
        }
        var head = point.add(fall.offset().scale(1 - age / (double)FLIGHT));
        var trail = fall.offset().normalize();
        level.sendParticles(ParticleTypes.END_ROD, head.x, head.y, head.z, 2, .035, .035, .035, .012);
        for (int i = 0; i < 5; i++) {
            var p = head.add(trail.scale(i * .23));
            level.sendParticles(GLOW, p.x, p.y, p.z, 1, .026, .026, .026, 0);
        }
    }
}
