package xbgd;

import com.google.gson.Gson;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

record AquaticCatalog(String id, boolean sea, int quality, int minSize, int maxSize, int price) {
    private static final List<AquaticCatalog> ALL;
    private static final Map<String, AquaticCatalog> IDS;
    static {
        try (var reader = new InputStreamReader(Objects.requireNonNull(
                AquaticCatalog.class.getResourceAsStream("/xbgd-aquatic.json")), StandardCharsets.UTF_8)) {
            ALL = List.copyOf(Arrays.asList(new Gson().fromJson(reader, AquaticCatalog[].class)));
        } catch (java.io.IOException ex) {
            throw new ExceptionInInitializerError(ex);
        }
        IDS = ALL.stream().collect(Collectors.toUnmodifiableMap(AquaticCatalog::id, Function.identity()));
    }

    static void register() {
        for (var fish : ALL) Xbgd.ITEMS.registerSimpleItem(fish.id, new Item.Properties());
    }

    static AquaticCatalog byId(String id) { return IDS.get(id); }

    static AquaticCatalog of(ItemStack stack) {
        var key = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return key.getNamespace().equals(Xbgd.ID) ? byId(key.getPath()) : null;
    }

    ItemStack stack() { return new ItemStack(BuiltInRegistries.ITEM.get(Xbgd.id(id))); }

    ItemStack caught(RandomSource random) {
        var result = stack();
        var data = new CompoundTag();
        var reference = CreatureReference.of(id);
        var band = reference == null ? null : reference.roll(random);
        int size = band == null ? CatchSizes.roll(minSize, maxSize, random) : band.size();
        if (size > 0) data.putInt("size", size);
        int value = band == null ? price : band.price();
        if (value > 0) data.putLong("xbgd_sale_price", value);
        if (!data.isEmpty()) result.set(DataComponents.CUSTOM_DATA, CustomData.of(data));
        return result;
    }

    int weight() {
        return switch (quality) {
            case 4 -> 2;
            case 3 -> 6;
            case 2 -> 13;
            default -> 24;
        };
    }

    static List<AquaticCatalog> all() { return ALL; }

    static List<AquaticCatalog> available(FishHabitat.Water water, Predicate<AquaticCatalog> size) {
        return ALL.stream().filter(size).filter(water::permits).toList();
    }

    static AquaticCatalog choose(List<AquaticCatalog> pool, RandomSource random) {
        if (pool.isEmpty()) return null;
        int value = random.nextInt(pool.stream().mapToInt(AquaticCatalog::weight).sum());
        for (var fish : pool) {
            value -= fish.weight();
            if (value < 0) return fish;
        }
        throw new IllegalStateException("No aquatic catch for selected habitat");
    }
}
