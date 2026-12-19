package xbgd;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.List;

final class WildCropFeature extends Feature<NoneFeatureConfiguration> {
    static final TagKey<Block> SUPPORTS = TagKey.create(Registries.BLOCK, Xbgd.id("wild_crop_ground"));
    private static final DeferredRegister<Feature<?>> FEATURES = DeferredRegister.create(Registries.FEATURE, Xbgd.ID);
    static final Heightmap.Types SURFACE = Heightmap.Types.MOTION_BLOCKING;
    private static final List<Profile> PROFILES = List.of(
            profile("meadow", "wheat", "corn", "cabbage", "carrot"),
            profile("woodland", "strawberry", "garlic", "cucumber", "tomato"),
            profile("cool", "potato", "blueberry"),
            profile("wetland", "rice", "cucumber"),
            profile("tropical", "passion_fruit", "pineapple", "melon", "tomato"),
            profile("savanna", "pepper", "corn", "eggplant", "melon"),
            profile("dry", "dragon_fruit", "pepper")
    );

    static {
        FEATURES.register("wild_crops", WildCropFeature::new);
        FEATURES.register("village_market", VillageMarket::new);
    }

    static void register(IEventBus bus) {
        FEATURES.register(bus);
    }

    private WildCropFeature() {
        super(NoneFeatureConfiguration.CODEC);
    }

    @Override
    public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
        WorldGenLevel level = context.level();
        BlockPos origin = context.origin();
        List<String> crops = cropsFor(level.getBiome(origin));
        if (crops.isEmpty()) return false;
        RandomSource random = context.random();
        String cropId = crops.get(random.nextInt(crops.size()));
        if (!(BuiltInRegistries.BLOCK.get(Xbgd.id(cropId + "_crop")) instanceof SeasonCrop crop)) return false;
        var ripe = crop.defaultBlockState().setValue(SeasonCrop.STAGE, SeasonCrop.RIPE).setValue(SeasonCrop.WILD, true);
        boolean field = random.nextInt(3) == 0;
        int remaining = field ? 12 : 2 + random.nextInt(4);
        int cornerX = Math.clamp(origin.getX()-2, origin.getX() & ~15, (origin.getX() & ~15)+12);
        int cornerZ = Math.clamp(origin.getZ()-1, origin.getZ() & ~15, (origin.getZ() & ~15)+13);
        int placed = 0;
        for (int attempt = 0; attempt < 12 && remaining > 0; attempt++) {
            int x = field ? cornerX+attempt%4 : origin.getX() + (attempt == 0 ? 0 : random.nextInt(7) - 3);
            int z = field ? cornerZ+attempt/4 : origin.getZ() + (attempt == 0 ? 0 : random.nextInt(7) - 3);
            if ((x >> 4) != (origin.getX() >> 4) || (z >> 4) != (origin.getZ() >> 4)) continue;
            BlockPos target = level.getHeightmapPos(SURFACE, new BlockPos(x, origin.getY(), z));
            if (Math.abs(target.getY() - origin.getY()) > 2 || !canPlaceAt(level, target)) continue;
            if (!cropsFor(level.getBiome(target)).contains(cropId)) continue;
            int grade = grade(random.nextInt(100));
            var plant = ripe.setValue(SeasonCrop.FRUIT_VARIANT, grade)
                    .setValue(SeasonCrop.FRUIT_COUNT, CropHarvest.multiple(grade) ? 1 + random.nextInt(3) : 1);
            if (level.setBlock(target, plant, Block.UPDATE_CLIENTS)) {
                remaining--;
                placed++;
            }
        }
        return placed > 0;
    }

    static int grade(int roll) {
        return roll < 3 ? CropHarvest.ODD : roll < 6 ? CropHarvest.BOUNTIFUL : CropHarvest.NORMAL;
    }

    static boolean canPlaceAt(LevelReader level, BlockPos pos) {
        return !level.isOutsideBuildHeight(pos) && !level.isOutsideBuildHeight(pos.below())
                && level.isEmptyBlock(pos) && level.getFluidState(pos).isEmpty()
                && level.getBlockState(pos.below()).is(SUPPORTS);
    }

    static List<String> cropsFor(Holder<Biome> biome) {
        return PROFILES.stream().filter(profile -> biome.is(profile.biomes()))
                .flatMap(profile -> profile.crops().stream()).distinct().toList();
    }

    private static Profile profile(String tag, String... crops) {
        return new Profile(TagKey.create(Registries.BIOME, Xbgd.id("wild_crops/" + tag)), List.of(crops));
    }

    private record Profile(TagKey<Biome> biomes, List<String> crops) {}
}
