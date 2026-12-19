package xbgd;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;

final class FishHabitat {
    static final TagKey<Biome> SALT = TagKey.create(Registries.BIOME, Xbgd.id("fish/saltwater"));

    static boolean salt(Holder<Biome> biome) {
        if (biome.is(SALT) || biome.is(BiomeTags.IS_OCEAN) || biome.is(BiomeTags.IS_BEACH)) return true;
        if (biome.is(RIVER) || biome.is(FRESH) || biome.is(BiomeTags.IS_RIVER)) return false;
        return named(biome, "ocean", "sea", "beach", "coast", "coastal");
    }

    private static TagKey<Biome> tag(String name) {
        return TagKey.create(Registries.BIOME, Xbgd.id("fish/" + name));
    }

    private static final TagKey<Biome> FRESH = tag("freshwater"), RIVER = tag("river"), MOUNTAIN_LAKE = tag("mountain_lake"),
            LOWLAND_LAKE = tag("lowland_lake"), BELOW_FALLS = tag("below_falls"),
            HEXIA = tag("hexia"), TAFFEH = tag("taffeh"), ISLET = tag("islet");

    static boolean river(Holder<Biome> biome) {
        return biome.is(RIVER) || biome.is(BiomeTags.IS_RIVER)
                || !salt(biome) && !biome.is(LOWLAND_LAKE) && !biome.is(MOUNTAIN_LAKE)
                && named(biome, "river", "stream", "creek");
    }

    private static boolean named(Holder<Biome> biome, String... words) {
        return biome.unwrapKey().map(key -> {
            var path = key.location().getPath();
            for (var token : path.split("[_./-]")) for (var word : words)
                if (token.equals(word)) return true;
            return false;
        }).orElse(false);
    }

    record Water(boolean salt, String habitat, boolean hexia, boolean islet, long time,
                 Biome.Precipitation precipitation, boolean raining) {
        boolean permits(AquaticCatalog fish) {
            var reference = CreatureReference.of(fish.id());
            if (reference != null) {
                return habitat.equals(reference.habitat()) && ShoreSpecies.allowsSeason(reference.seasons(), time)
                        && permitsConditions(reference.time(), reference.weather(), reference.region());
            }
            if (fish.sea() != salt) return false;
            var data = FishObservations.of(fish.id());
            if (data == null) return true;
            if (!habitat.equals(data.habitat()) && !("river".equals(data.habitat()) && "below_falls".equals(habitat)))
                return false;
            return permitsConditions(data);
        }

        boolean permitsConditions(FishObservations data) {
            if (data == null) return true;
            return permitsConditions(data.time(), data.weather(), data.region());
        }

        private boolean permitsConditions(String hours, String weather, String region) {
            return ShoreSpecies.allowsTime(hours, time)
                    && ShoreSpecies.allowsWeather(weather, precipitation, raining)
                    && switch (region) {
                        case "hexia" -> hexia;
                        case "taffeh" -> !hexia;
                        case "hexia_islet" -> hexia && islet;
                        case "taffeh_islet" -> !hexia && islet;
                        case "islet", "islet_only" -> islet;
                        case "snow_islet", "snow_season_islet" -> islet && precipitation == Biome.Precipitation.SNOW;
                        default -> true;
                    };
        }
    }

    static Water at(Level level, BlockPos pos) {
        var biome = level.getBiome(pos);
        boolean marine = salt(biome);
        boolean hexia = biome.is(HEXIA) || (!biome.is(TAFFEH) && biome.value().getBaseTemperature() >= .8f);
        String habitat;
        if (marine) habitat = "coast";
        else if (biome.is(BELOW_FALLS) || belowFalls(level, pos)) habitat = "below_falls";
        else if (river(biome)) habitat = "river";
        else if (biome.is(MOUNTAIN_LAKE)) habitat = "mountain_lake";
        else if (biome.is(LOWLAND_LAKE)) habitat = "lowland_lake";
        else if (pos.getY() >= level.getSeaLevel() + 24) habitat = "mountain_lake";
        else habitat = "lowland_lake";
        return new Water(marine, habitat, hexia, biome.is(ISLET) || nearIslet(level, pos),
                level.getDayTime(), biome.value().getPrecipitationAt(pos), level.isRaining());
    }

    private static boolean belowFalls(Level level, BlockPos pos) {
        var cursor = new BlockPos.MutableBlockPos();
        for (int x = -3; x <= 3; x++) for (int z = -3; z <= 3; z++) {
            cursor.setWithOffset(pos, x, 1, z);
            if (!level.hasChunkAt(cursor)) continue;
            var low = level.getFluidState(cursor);
            if (!low.is(FluidTags.WATER) || low.isSource()) continue;
            var high = level.getFluidState(cursor.move(0, 2, 0));
            if (high.is(FluidTags.WATER) && !high.isSource()) return true;
        }
        return false;
    }

    private static boolean nearIslet(Level level, BlockPos pos) {
        int water = 0;
        for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) {
            if (x == 0 && z == 0) continue;
            var sample = pos.offset(x * 12, 0, z * 12);
            if (!level.hasChunkAt(sample)) return false;
            if (level.getFluidState(sample).is(FluidTags.WATER)) water++;
        }
        return water >= 6 && water < 8;
    }
}
