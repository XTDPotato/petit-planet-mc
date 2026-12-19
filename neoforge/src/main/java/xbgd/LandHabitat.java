package xbgd;

import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.levelgen.Heightmap;

final class LandHabitat {
    private static final TagKey<Biome> HEXIA = TagKey.create(Registries.BIOME, Xbgd.id("fish/hexia"));
    private static final TagKey<Biome> TAFFEH = TagKey.create(Registries.BIOME, Xbgd.id("fish/taffeh"));
    private static final TagKey<Biome> ISLET = TagKey.create(Registries.BIOME, Xbgd.id("fish/islet"));

    static boolean conditions(ServerLevelAccessor level, BlockPos pos, String region,
                              String time, String weather, java.util.List<String> seasons) {
        var world = level.getLevel();
        var biome = level.getBiome(pos);
        var precipitation = biome.value().getPrecipitationAt(pos);
        if (!ShoreSpecies.allowsTime(time, world.getDayTime()) || !ShoreSpecies.allowsSeason(seasons, world.getDayTime())
                || !ShoreSpecies.allowsWeather(weather, precipitation, world.isRaining())) return false;
        boolean warm = biome.is(HEXIA) || !biome.is(TAFFEH) && biome.value().getBaseTemperature() >= .8f;
        if (region.startsWith("hexia") && !warm || region.startsWith("taffeh") && warm) return false;
        if (region.equals("snow_islet") && precipitation != Biome.Precipitation.SNOW) return false;
        return !region.endsWith("islet") || biome.is(ISLET) || nearIslet(level, pos);
    }

    static boolean allows(ServerLevelAccessor level, BlockPos pos, String habitat) {
        var ground = level.getBlockState(pos.below());
        if (!ground.isFaceSturdy(level, pos.below(), Direction.UP)
                || !level.getFluidState(pos).isEmpty() || !level.getBlockState(pos).getCollisionShape(level, pos).isEmpty()
                || (!habitat.equals("rock") && !habitat.equals("trunk") && !level.canSeeSky(pos.above(2))
                    && pos.getY() < level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                            pos.getX(), pos.getZ())))
            return false;
        return switch (habitat) {
            case "grass" -> ground.is(BlockTags.DIRT) || ground.is(Blocks.GRASS_BLOCK);
            case "bush" -> nearby(level, pos, 4, p -> level.getBlockState(p).is(BlockTags.LEAVES)
                    || level.getBlockState(p).is(GrassClump.BLOCK.get()));
            case "grass_clump" -> nearby(level, pos, 4, p -> level.getBlockState(p).is(GrassClump.BLOCK.get()));
            case "trunk" -> nearby(level, pos, 2, p -> level.getBlockState(p).is(BlockTags.LOGS));
            case "flowers" -> nearby(level, pos, 4, p -> level.getBlockState(p).is(BlockTags.FLOWERS));
            case "crops" -> nearby(level, pos, 4, p -> level.getBlockState(p).getBlock() instanceof CropBlock);
            case "river" -> nearby(level, pos, 5, p -> level.getFluidState(p).is(FluidTags.WATER)
                    && FishHabitat.river(level.getBiome(p)));
            case "rock" -> ShoreSpecies.rockBank(ground);
            case "cliff" -> pos.getY() >= level.getSeaLevel() + 20
                    && nearby(level, pos.below(2), 2, level::isEmptyBlock);
            case "air" -> level.getBlockState(pos.above()).isAir();
            default -> true;
        };
    }

    static boolean allows(ServerLevelAccessor level, BlockPos pos, String habitat, String region,
                          String time, String weather) {
        return conditions(level, pos, region, time, weather, null) && allows(level, pos, habitat);
    }

    private static boolean nearby(ServerLevelAccessor level, BlockPos pos, int radius, Predicate<BlockPos> matches) {
        for (var p : BlockPos.betweenClosed(pos.offset(-radius, -1, -radius), pos.offset(radius, 2, radius))) {
            if (level.getLevel().hasChunkAt(p) && matches.test(p)) return true;
        }
        return false;
    }

    private static boolean nearIslet(ServerLevelAccessor level, BlockPos pos) {
        int wet = 0;
        for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) {
            if (x == 0 && z == 0) continue;
            var sample = new BlockPos(pos.getX() + x*16, level.getSeaLevel()-1, pos.getZ() + z*16);
            if (level.getLevel().hasChunkAt(sample) && level.getFluidState(sample).is(FluidTags.WATER)
                    && FishHabitat.salt(level.getBiome(sample))) wet++;
        }
        return wet >= 6;
    }
}
