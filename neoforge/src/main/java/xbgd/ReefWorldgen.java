package xbgd;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.registries.DeferredRegister;

final class ReefWorldgen extends Feature<NoneFeatureConfiguration> {
    private static final DeferredRegister<Feature<?>> FEATURES = DeferredRegister.create(Registries.FEATURE, Xbgd.ID);
    private static final int SITE_ATTEMPTS = 12;
    private static final int WATER_DISTANCE = 5;

    static {
        FEATURES.register("coastal_reefs", ReefWorldgen::new);
    }

    static void register(IEventBus bus) {
        FEATURES.register(bus);
    }

    private ReefWorldgen() {
        super(NoneFeatureConfiguration.CODEC);
    }

    @Override public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
        if (!(context.level() instanceof WorldGenRegion region)) return false;
        var chunk = region.getCenter();
        var random = context.random();
        ItemStack stack = new ItemStack(switch (random.nextInt(5)) {
            case 0 -> Xbgd.SHORE_REEF_SINGLE.get();
            case 1 -> Xbgd.SHORE_REEF.get();
            case 2 -> Xbgd.SHORE_REEF_TRIPLE.get();
            case 3 -> Xbgd.SHORE_REEF_LOW.get();
            default -> Xbgd.SHORE_REEF_CAP.get();
        });
        var size = DecorationSize.of(stack);
        int rotation = random.nextInt(4);
        for (int tryIndex = 0; tryIndex < SITE_ATTEMPTS; tryIndex++) {
            int x = chunk.getBlockX(2 + random.nextInt(12));
            int z = chunk.getBlockZ(2 + random.nextInt(12));
            var surface = region.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, new BlockPos(x, 0, z));
            double offsetX = (int) size.width(rotation) % 2 == 0 ? 0 : .5;
            double offsetZ = (int) size.depth(rotation) % 2 == 0 ? 0 : .5;
            var point = new Vec3(x + offsetX, surface.getY(), z + offsetZ);
            if (!canPlace(region, chunk, point, size, rotation)) continue;
            return region.addFreshEntity(GroundParcel.decoration(region.getLevel(), stack, point, rotation));
        }
        return false;
    }

    static boolean canPlace(LevelReader level, ChunkPos chunk, Vec3 point, DecorationSize size, int rotation) {
        double halfWidth = size.width(rotation) / 2 - .001;
        double halfDepth = size.depth(rotation) / 2 - .001;
        var lower = BlockPos.containing(point.x - halfWidth, point.y, point.z - halfDepth);
        var upper = BlockPos.containing(point.x + halfWidth, point.y + size.height() - .001, point.z + halfDepth);
        if (!chunk.equals(new ChunkPos(lower)) || !chunk.equals(new ChunkPos(upper)) || !level.hasChunkAt(lower)
                || level.isOutsideBuildHeight(lower.below()) || level.isOutsideBuildHeight(upper)
                || !level.getWorldBorder().isWithinBounds(lower) || !level.getWorldBorder().isWithinBounds(upper))
            return false;
        for (var column : BlockPos.betweenClosed(lower.below(), upper.atY(lower.getY() - 1))) {
            var ground = level.getBlockState(column);
            if (!(ground.is(BlockTags.SAND) || ground.is(Tags.Blocks.SANDS))
                    || !ground.isFaceSturdy(level, column, Direction.UP)) return false;
            var air = column.above();
            if (!openToSky(level, air)) return false;
            for (int y = air.getY(); y <= upper.getY(); y++) {
                var volume = air.atY(y);
                if (!level.isEmptyBlock(volume) || !level.getFluidState(volume).isEmpty()) return false;
            }
        }
        return nearOpenOcean(level, BlockPos.containing(point));
    }

    private static boolean nearOpenOcean(LevelReader level, BlockPos point) {
        for (int dx = -WATER_DISTANCE; dx <= WATER_DISTANCE; dx++) {
            for (int dz = -WATER_DISTANCE; dz <= WATER_DISTANCE; dz++) {
                if (dx * dx + dz * dz > WATER_DISTANCE * WATER_DISTANCE) continue;
                var column = point.offset(dx, 0, dz);
                if (!level.hasChunkAt(column)) continue;
                for (int dy = 0; dy >= -3; dy--) {
                    var water = column.offset(0, dy, 0);
                    if (level.isOutsideBuildHeight(water) || !level.getFluidState(water).is(FluidTags.WATER)
                            || !level.getFluidState(water).isSource()) continue;
                    var above = water.above();
                    if (level.getBlockState(water).getCollisionShape(level, water).isEmpty()
                            && level.getFluidState(above).isEmpty() && openToSky(level, above)
                            && FishHabitat.salt(level.getBiome(water))) return true;
                }
            }
        }
        return false;
    }

    private static boolean openToSky(LevelReader level, BlockPos pos) {
        // Features are placed before sky-light propagation.
        return level.getHeight(Heightmap.Types.MOTION_BLOCKING, pos.getX(), pos.getZ()) <= pos.getY();
    }
}
