package xbgd;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import net.minecraft.network.chat.Component;
import net.minecraft.util.RandomSource;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

record CreatureReference(String slug, String habitat, String region, String time, String weather,
                         List<String> seasons, List<Band> bands) {
    private static final Map<String, CreatureReference> ENTRIES = load();

    record Band(int min, int max, int weight, int price) {
        int size() { return min + (max - min) / 2; }
    }

    static CreatureReference of(String id) { return ENTRIES.get(id); }

    private static Map<String, CreatureReference> load() {
        try (var reader = new InputStreamReader(Objects.requireNonNull(
                CreatureReference.class.getResourceAsStream("/xbgd-starcove-creatures.json")), StandardCharsets.UTF_8)) {
            return Map.copyOf(new Gson().fromJson(reader, new TypeToken<Map<String, CreatureReference>>() {}.getType()));
        } catch (java.io.IOException ex) {
            throw new ExceptionInInitializerError(ex);
        }
    }

    Band roll(RandomSource random) {
        int pick = random.nextInt(bands.stream().mapToInt(Band::weight).sum());
        for (var band : bands) if ((pick -= band.weight()) < 0) return band;
        throw new IllegalStateException("Invalid size weights for " + slug);
    }

    Band nearest(int size) {
        return bands.stream().min(Comparator.comparingLong(b -> Math.abs((long) b.size() - size))).orElseThrow();
    }

    void appendSizes(List<FoodDetails.Row> rows) {
        for (int i = 0; i < bands.size(); i++) {
            var band = bands.get(i);
            String min = String.format(Locale.ROOT, "%.2f", band.min() / 100.0);
            String size = band.min() == band.max() ? min
                    : min + String.format(Locale.ROOT, "\u2013%.2f", band.max() / 100.0);
            rows.add(new FoodDetails.Row("detail.xbgd.creature.size_star." + (i + 1),
                    Component.translatable("detail.xbgd.creature.size_band", size, band.weight() + "%", band.price()).getString()));
        }
    }

    String seasonLabel() {
        return seasons.stream().map(s -> Component.translatable("detail.xbgd.shore.season." + s).getString())
                .collect(java.util.stream.Collectors.joining(" / "));
    }
}
