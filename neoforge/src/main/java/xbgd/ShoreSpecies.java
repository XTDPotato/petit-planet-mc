package xbgd;

import com.google.gson.Gson;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.SpawnPlacementTypes;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.MobSpawnSettings;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.neoforge.event.entity.RegisterSpawnPlacementsEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.common.DeferredSpawnEggItem;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;

final class ShoreSpecies {
    private static final String OBSERVATION = "detail.xbgd.fish.observation.";
    private static final TagKey<Biome> HEXIA = TagKey.create(Registries.BIOME, Xbgd.id("shore/hexia"));
    private static final TagKey<Biome> TAFFEH = TagKey.create(Registries.BIOME, Xbgd.id("shore/taffeh"));
    private static final TagKey<Biome> ISLET = TagKey.create(Registries.BIOME, Xbgd.id("fish/islet"));
    private static final List<ShoreSpecies> ALL = java.util.stream.Stream.concat(
            load("shore").stream(), load("land").stream()).toList();
    private static final Map<String, ShoreSpecies> IDS = ALL.stream()
            .collect(Collectors.toUnmodifiableMap(species -> species.id, Function.identity()));
    private static final Map<EntityType<?>, ShoreSpecies> ENTITIES = new java.util.IdentityHashMap<>();

    private record Datum(String id, String habitat, String ground, String region, String time,
                         String weather, Integer quality, Integer min, Integer max, Integer recordedPrice,
                         boolean mobile, String landGroup, boolean airborne, String observedGrade, String observedVersion,
                         List<String> seasons, String tool, List<Integer> sell, String latin) {}

    final String id;
    final boolean mobile;
    final int quality;
    final ShoreMotion motion;
    private final Datum data;
    private final CreatureReference reference;
    DeferredHolder<EntityType<?>, EntityType<ShoreCrab>> entity;
    DeferredItem<Item> item;
    DeferredItem<Item> egg;

    private ShoreSpecies(Datum data) {
        this.data = data;
        id = data.id;
        reference = CreatureReference.of(id);
        mobile = data.mobile;
        quality = data.quality == null ? 0 : data.quality;
        motion = land() ? null : ShoreMotion.forId(id);
    }

    private static List<ShoreSpecies> load(String catalog) {
        try (var reader = new InputStreamReader(Objects.requireNonNull(
                ShoreSpecies.class.getResourceAsStream("/xbgd-" + catalog + ".json")), StandardCharsets.UTF_8)) {
            return Arrays.stream(new Gson().fromJson(reader, Datum[].class)).map(ShoreSpecies::new).toList();
        } catch (java.io.IOException ex) {
            throw new ExceptionInInitializerError(ex);
        }
    }

    static List<ShoreSpecies> all() { return ALL; }

    static void register() {
        for (var species : ALL) {
            float width = species.land() ? Math.clamp(species.referenceSize() / 1800f, .27f, .67f)
                    : Math.clamp(species.referenceSize() / 3600f, .26f, .65f);
            species.entity = Xbgd.ENTITIES.register(species.id, () -> {
                var type = EntityType.Builder.<ShoreCrab>of(ShoreCrab::new, MobCategory.CREATURE)
                        .sized(width, width*.56f).clientTrackingRange(8).build("xbgd:" + species.id);
                ENTITIES.put(type, species);
                return type;
            });
            species.item = Xbgd.ITEMS.registerSimpleItem(species.id, new Item.Properties());
            if (species.land()) {
                species.egg = Xbgd.ITEMS.<Item>register(species.id + "_spawn_egg",
                        () -> new DeferredSpawnEggItem(species.entity, -1, -1, new Item.Properties()));
            }
        }
    }

    static void creative(CreativeModeTab.Output output, boolean eggs) {
        for (var species : ALL) {
            if (species.land()) output.accept(eggs ? species.egg : species.item);
        }
    }

    static ShoreSpecies of(EntityType<?> type) { return ENTITIES.get(type); }

    static ShoreSpecies of(ItemStack stack) {
        var key = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return key.getNamespace().equals(Xbgd.ID) ? byId(key.getPath()) : null;
    }

    static ShoreSpecies byId(String id) { return IDS.get(id); }

    int min() { return reference != null ? reference.bands().getFirst().size() : data.min == null ? 0 : data.min; }
    int max() { return reference != null ? reference.bands().getLast().size() : data.max == null ? 0 : data.max; }
    int referenceSize() { return min() == 0 ? (land() ? 500 : 1425) : (min() + max()) / 2; }
    int rollSize(net.minecraft.util.RandomSource random) {
        return reference == null ? CatchSizes.roll(min(), max(), random) : reference.roll(random).size();
    }
    int nearestSize(int size) {
        return reference == null ? CatchSizes.nearestTier(min(), max(), size) : reference.nearest(size).size();
    }
    int salePrice(int size) {
        return reference == null || size <= 0 ? 0 : reference.nearest(size).price();
    }
    String habitat() { return reference == null ? data.habitat : reference.habitat(); }
    private String region() { return reference == null ? data.region : reference.region(); }
    private String time() { return reference == null ? data.time : reference.time(); }
    private String weather() { return reference == null ? data.weather : reference.weather(); }
    private List<String> seasons() { return reference == null ? data.seasons : reference.seasons(); }
    boolean mineDweller() { return "mine".equals(habitat()); }
    boolean canEmergeFromMine(ServerLevel level, BlockPos pos) {
        return mineDweller() && LandHabitat.conditions(level, pos, region(), time(), weather(), seasons());
    }
    boolean land() { return data.landGroup != null; }
    String landGroup() { return data.landGroup; }
    boolean butterfly() { return "4".equals(data.landGroup); }
    boolean grasshopper() { return id.equals("bug_grasshopper"); }
    boolean groundInsect() { return land() && !airborne() && !"0".equals(data.landGroup); }
    boolean snowIslet() { return "snow_islet".equals(region()); }
    boolean airborne() {
        if (!land()) return false;
        if (data.airborne || "air".equals(habitat()) || id.equals("bug_kabuto_beetle")) return true;
        return switch (data.landGroup) {
            case "2", "4", "6", "7", "12" -> true;
            default -> false;
        };
    }
    boolean climbsTrunks() { return land() && ("trunk".equals(habitat())
            || airborne() && !"7".equals(data.landGroup)); }
    String habitatKey() { return (land() ? "detail.xbgd.land.habitat." : OBSERVATION + "habitat.") + habitat(); }
    Component category() {
        if (!land()) return Component.translatable("detail.xbgd.item.specimen.category");
        return Component.translatable("detail.xbgd.land." + ("0".equals(data.landGroup) ? "animal" : "category"),
                Component.translatable("detail.xbgd.land.group." + data.landGroup));
    }

    List<FoodDetails.Row> details() {
        var rows = new ArrayList<FoodDetails.Row>();
        add(rows, "habitat", habitatKey());
        add(rows, "region", (snowIslet() ? "detail.xbgd.land.region." : OBSERVATION + "region.") + region());
        add(rows, "time", OBSERVATION + "time." + time());
        if (weather() != null) add(rows, "weather", OBSERVATION + "weather." + weather());
        if (data.observedGrade != null) add(rows, "quality", OBSERVATION + "quality." + data.observedGrade);
        else if (data.quality != null) add(rows, "quality",
                "detail.xbgd.shore.grade." + ItemQuality.fromGrade(quality).grade);
        if (reference != null) reference.appendSizes(rows);
        else if (data.min != null) rows.add(new FoodDetails.Row(OBSERVATION + "size",
                data.min.equals(data.max) ? String.format(Locale.ROOT, "%.2f", data.min/100.0)
                        : String.format(Locale.ROOT, "%.2f\u2013%.2f", data.min/100.0, data.max/100.0)));
        if (reference == null && data.sell != null && !data.sell.isEmpty()) {
            rows.add(new FoodDetails.Row("detail.xbgd.shore.sell", data.sell.stream()
                    .map(String::valueOf).collect(Collectors.joining(" / "))));
        } else if (reference == null && data.recordedPrice != null) {
            rows.add(new FoodDetails.Row(OBSERVATION + "max_price", data.recordedPrice.toString()));
        }
        if (seasons() != null) rows.add(new FoodDetails.Row("detail.xbgd.shore.season",
                seasons().stream().map(s -> Component.translatable("detail.xbgd.shore.season." + s).getString())
                        .collect(Collectors.joining(" / "))));
        if (data.tool != null) addShore(rows, "tool", "detail.xbgd.shore.tool." + data.tool);
        if (data.latin != null) rows.add(new FoodDetails.Row("detail.xbgd.shore.latin", data.latin));
        if (!land()) for (String field : List.of("type", "recipes", "gallery")) {
            String key = "detail.xbgd.shore." + field + "." + id;
            if (net.minecraft.locale.Language.getInstance().has(key)) addShore(rows, field, key);
        }
        if (data.observedVersion != null) add(rows, "version", OBSERVATION + "version." + data.observedVersion);
        return rows;
    }

    private static void add(List<FoodDetails.Row> rows, String field, String value) {
        rows.add(new FoodDetails.Row(OBSERVATION + field, Component.translatable(value).getString()));
    }

    private static void addShore(List<FoodDetails.Row> rows, String field, String value) {
        rows.add(new FoodDetails.Row("detail.xbgd.shore." + field, Component.translatable(value).getString()));
    }

    static boolean allowsSeason(List<String> seasons, long dayTime) {
        if (seasons == null || seasons.contains("all")) return true;
        return seasons.contains(WorldSeason.at(dayTime).id);
    }

    static boolean allowsTime(String time, long dayTime) {
        boolean day = Math.floorMod(dayTime, 24_000) < 12_000;
        return !"day".equals(time) && !"night".equals(time) || day == "day".equals(time);
    }

    static boolean allowsWeather(String weather, Biome.Precipitation precipitation, boolean raining) {
        return weather == null || switch (weather) {
            case "rain" -> raining && precipitation == Biome.Precipitation.RAIN;
            case "snow" -> raining && precipitation == Biome.Precipitation.SNOW;
            default -> true;
        };
    }

    static void placements(RegisterSpawnPlacementsEvent event) {
        for (var species : ALL) {
            event.register(species.entity.get(), SpawnPlacementTypes.ON_GROUND, Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                    (type, level, reason, pos, random) -> species.canSpawn(level, pos),
                    RegisterSpawnPlacementsEvent.Operation.REPLACE);
        }
    }

    boolean canSpawn(ServerLevelAccessor level, BlockPos pos) {
        if (land()) return !mineDweller() && LandHabitat.conditions(level, pos, region(), time(), weather(), seasons())
                && LandHabitat.allows(level, pos, habitat());
        return canSpawnOnBank(level, pos, bank(level, pos));
    }

    record Bank(int seaDistance, int riverDistance) {
        boolean present() { return Math.min(seaDistance, riverDistance) <= 6; }
    }

    static Bank bank(ServerLevelAccessor level, BlockPos pos) {
        if (!validBankPosition(level, pos)) return new Bank(7, 7);
        return new Bank(waterDistance(level, pos, 6, true), waterDistance(level, pos, 6, false));
    }

    static List<ShoreSpecies> eligibleOnBank(ServerLevel level, BlockPos pos, Predicate<ShoreSpecies> allowed) {
        if (!level.hasChunkAt(pos) || !level.getWorldBorder().isWithinBounds(pos)) return List.of();
        var bank = bank(level, pos);
        if (!bank.present()) return List.of();
        return ALL.stream().filter(species -> !species.land() && allowed.test(species)
                && species.canSpawnOnBank(level, pos, bank)).toList();
    }

    static ShoreSpecies selectOnBank(ServerLevel level, BlockPos pos, Predicate<ShoreSpecies> allowed) {
        ShoreSpecies selected = null;
        int total = 0;
        for (var species : eligibleOnBank(level, pos, allowed)) {
            int weight = species.quality >= 4 ? 2 : species.quality >= 2 ? 6 : 12;
            total += weight;
            if (level.getRandom().nextInt(total) < weight) selected = species;
        }
        return selected;
    }

    boolean canSpawnOnBank(ServerLevelAccessor level, BlockPos pos, Bank bank) {
        int radius = "land".equals(data.habitat) ? 6 : 3;
        return bank.seaDistance <= radius && allowsBank(level, pos, false)
                || bank.riverDistance <= radius && allowsBank(level, pos, true);
    }

    static void riverSpawns(LevelEvent.PotentialSpawns event) {
        if (event.getMobCategory() != MobCategory.CREATURE
                || !(event.getLevel() instanceof ServerLevel level)) return;
        var pos = event.getPos();
        if (!validBankPosition(level, pos) || !nearRiver(level, pos, 3)) return;
        var present = event.getSpawnerDataList().stream().<EntityType<?>>map(entry -> entry.type).collect(Collectors.toSet());
        for (var species : ALL) {
            if (species.land() || !species.allowsBank(level, pos, true)) continue;
            var type = species.entity.get();
            if (present.add(type)) event.addSpawnerData(new MobSpawnSettings.SpawnerData(type,
                    species.quality >= 4 ? 4 : species.quality >= 2 ? 8 : 12, 1, 1));
        }
    }

    private static boolean validBankPosition(ServerLevelAccessor level, BlockPos pos) {
        return level.getFluidState(pos).isEmpty() && level.getBlockState(pos).getCollisionShape(level, pos).isEmpty()
                && level.canSeeSky(pos)
                && level.getBlockState(pos.below()).isFaceSturdy(level, pos.below(), net.minecraft.core.Direction.UP);
    }

    private boolean allowsBank(ServerLevelAccessor level, BlockPos pos, boolean river) {
        if (river && region().endsWith("islet")) return false;
        var biome = level.getBiome(pos);
        var world = level.getLevel();
        if (!allowsTime(time(), world.getDayTime()) ||
                !allowsSeason(seasons(), world.getDayTime()) ||
                !allowsWeather(weather(), biome.value().getPrecipitationAt(pos), world.isRaining())) return false;
        boolean hexia = biome.is(HEXIA) || !biome.is(TAFFEH) && biome.value().getBaseTemperature() >= .8f;
        if (region().startsWith("hexia") && !hexia || region().startsWith("taffeh") && hexia) return false;
        var ground = level.getBlockState(pos.below());
        boolean rock = rockBank(ground);
        boolean sand = ground.is(BlockTags.SAND) || ground.is(Tags.Blocks.SANDS);
        boolean softBank = ground.is(BlockTags.DIRT) || ground.is(Blocks.MUD) || ground.is(Blocks.CLAY);
        if (!(rock && !data.ground.equals("sand") || sand && !data.ground.equals("rock")
                || softBank && ("land".equals(data.habitat) || river && "both".equals(data.ground)))) return false;
        return !region().endsWith("islet") || biome.is(ISLET) || islet(level, pos);
    }

    static boolean nearRiver(ServerLevelAccessor level, BlockPos pos, int radius) {
        return waterDistance(level, pos, radius, false) <= radius;
    }

    static boolean rockBank(BlockState ground) {
        return ground.is(BlockTags.BASE_STONE_OVERWORLD) || ground.is(Tags.Blocks.STONES)
                || ground.is(Tags.Blocks.GRAVELS) || ground.is(Tags.Blocks.COBBLESTONES);
    }

    private static int waterDistance(ServerLevelAccessor level, BlockPos pos, int radius, boolean sea) {
        int closest = radius * radius + 1;
        var water = new BlockPos.MutableBlockPos();
        for (int x = -radius; x <= radius; x++) for (int z = -radius; z <= radius; z++) {
            int distance = x*x + z*z;
            if (distance >= closest) continue;
            water.setWithOffset(pos, x, 0, z);
            if (!level.hasChunkAt(water)) continue;
            for (int dy = 0; dy >= -3; dy--) {
                water.setY(pos.getY() + dy);
                var fluid = level.getFluidState(water);
                if (!fluid.is(FluidTags.WATER) || !fluid.isSource()
                        || !level.getBlockState(water).getCollisionShape(level, water).isEmpty()) continue;
                var above = water.above();
                if (level.getFluidState(above).isEmpty() && level.canSeeSky(above)
                        && (sea ? FishHabitat.salt(level.getBiome(water)) : FishHabitat.river(level.getBiome(water)))) {
                    closest = distance;
                    if (closest <= 1) return closest;
                    break;
                }
            }
        }
        return closest > radius * radius ? radius + 1 : (int) Math.ceil(Math.sqrt(closest));
    }

    private static boolean islet(ServerLevelAccessor level, BlockPos pos) {
        int surroundingWater = 0;
        for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) {
            if (x == 0 && z == 0) continue;
            var sample = new BlockPos(pos.getX()+x*16, level.getSeaLevel()-1, pos.getZ()+z*16);
            if (level.getLevel().hasChunkAt(sample) && level.getFluidState(sample).is(FluidTags.WATER)
                    && FishHabitat.salt(level.getBiome(sample))) surroundingWater++;
        }
        return surroundingWater >= 6;
    }
}
