package xbgd;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.SpawnPlacementTypes;
import net.minecraft.world.entity.animal.AbstractFish;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.neoforge.common.DeferredSpawnEggItem;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.event.entity.RegisterSpawnPlacementsEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;

final class AquaticSpawns {
    private record Species(DeferredHolder<EntityType<?>, EntityType<SurfaceFish>> entity,
                           DeferredItem<Item> egg) {}
    private static final Map<AquaticCatalog, Species> SPECIES = new LinkedHashMap<>();

    static void register() {
        for (var fish : AquaticCatalog.all()) {
            float width = fish.maxSize() <= 1500 ? .29f : large(fish) ? .65f : .46f;
            var entity = Xbgd.surfaceFish(fish.id(), width, width * .58f);
            var egg = Xbgd.ITEMS.<Item>register(fish.id() + "_spawn_egg",
                    () -> new DeferredSpawnEggItem(entity, 0xffffff, 0xffffff, new Item.Properties()));
            SPECIES.put(fish, new Species(entity, egg));
        }
    }

    static void creative(CreativeModeTab.Output output) {
        for (var species : SPECIES.values()) output.accept(species.egg);
    }

    static void attributes(EntityAttributeCreationEvent event) {
        for (var species : SPECIES.values()) event.put(species.entity.get(), AbstractFish.createAttributes().build());
    }

    static void forEachType(java.util.function.Consumer<EntityType<SurfaceFish>> action) {
        for (var species : SPECIES.values()) action.accept(species.entity.get());
    }

    static AquaticCatalog fixed(EntityType<?> type) {
        var key = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(type);
        return key.getNamespace().equals(Xbgd.ID) ? AquaticCatalog.byId(key.getPath()) : null;
    }

    static boolean large(AquaticCatalog fish) { return fish.maxSize() >= 4800; }

    private static Predicate<AquaticCatalog> size(EntityType<?> type) {
        if (type == Xbgd.SCHOOL.get()) return fish -> fish.maxSize() > 0 && fish.maxSize() <= 1500;
        if (type == Xbgd.LARGE_FISH.get()) return AquaticSpawns::large;
        return fish -> !large(fish) && (fish.maxSize() > 1500 || fish.maxSize() == 0);
    }

    static List<AquaticCatalog> available(EntityType<?> type, Level level, BlockPos pos) {
        return available(type, FishHabitat.at(level, pos));
    }

    static List<AquaticCatalog> available(EntityType<?> type, FishHabitat.Water water) {
        return AquaticCatalog.available(water, size(type));
    }

    static boolean hasSpecies(EntityType<?> type, FishHabitat.Water water) {
        var matchesSize = size(type);
        for (var species : AquaticCatalog.all())
            if (matchesSize.test(species) && water.permits(species)) return true;
        return false;
    }

    static boolean openWater(ServerLevelAccessor level, BlockPos pos) {
        if (!level.canSeeSky(pos.above()) || !level.getFluidState(pos).isSource()) return false;
        int neighbors = 0;
        for (var direction : Direction.Plane.HORIZONTAL) {
            var at = pos.relative(direction);
            if (level.getLevel().hasChunkAt(at) && level.getFluidState(at).is(FluidTags.WATER)
                    && ++neighbors >= 2) return true;
        }
        return false;
    }

    static void placements(RegisterSpawnPlacementsEvent event) {
        for (var fish : List.of(Xbgd.SCHOOL, Xbgd.MEDIUM_FISH, Xbgd.LARGE_FISH)) {
            event.register(fish.get(), SpawnPlacementTypes.IN_WATER, Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                    (type, level, reason, pos, random) -> SurfaceFish.surfaceWater(level, pos)
                            && (reason != MobSpawnType.NATURAL || (openWater(level, pos)
                                && hasSpecies(type, FishHabitat.at(level.getLevel(), pos)))),
                    RegisterSpawnPlacementsEvent.Operation.REPLACE);
        }
    }
}
