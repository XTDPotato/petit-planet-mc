package xbgd;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

record FishObservations(String habitat, String region, String time, String weather,
                        String quality, String size, Integer maxPrice, String version) {
    private static final String KEY = "detail.xbgd.fish.observation.";
    private static final Map<String, FishObservations> BY_SPECIES = load();

    static FishObservations of(String id) { return BY_SPECIES.get(id); }

    private static Map<String, FishObservations> load() {
        try (var reader = new InputStreamReader(Objects.requireNonNull(
                FishObservations.class.getResourceAsStream("/xbgd-fish-observations.json")), StandardCharsets.UTF_8)) {
            return Map.copyOf(new Gson().fromJson(reader, new TypeToken<Map<String, FishObservations>>() {}.getType()));
        } catch (java.io.IOException ex) {
            throw new ExceptionInInitializerError(ex);
        }
    }

    static List<FoodDetails.Row> rows(ItemStack stack) {
        var fish = AquaticCatalog.of(stack);
        var observed = fish == null ? null : BY_SPECIES.get(fish.id());
        var reference = fish == null ? null : CreatureReference.of(fish.id());
        if (observed == null && reference == null) return List.of();
        var rows = new ArrayList<FoodDetails.Row>();
        if (reference != null) {
            add(rows, "habitat", reference.habitat());
            add(rows, "region", reference.region().equals("snow_islet") ? "snow_season_islet" : reference.region());
            add(rows, "time", reference.time());
            add(rows, "weather", reference.weather());
            rows.add(new FoodDetails.Row("detail.xbgd.shore.season", reference.seasonLabel()));
            reference.appendSizes(rows);
        } else {
            add(rows, "habitat", observed.habitat);
            add(rows, "region", observed.region);
            add(rows, "time", observed.time);
            add(rows, "weather", observed.weather);
            if (observed.size != null) rows.add(new FoodDetails.Row(KEY + "size", observed.size));
            if (observed.maxPrice != null)
                rows.add(new FoodDetails.Row(KEY + "max_price", observed.maxPrice.toString()));
            add(rows, "version", observed.version);
        }
        if (observed != null) add(rows, "quality", observed.quality);
        return rows;
    }

    private static void add(List<FoodDetails.Row> rows, String field, String value) {
        if (value != null)
            rows.add(new FoodDetails.Row(KEY + field, Component.translatable(KEY + field + "." + value).getString()));
    }
}
