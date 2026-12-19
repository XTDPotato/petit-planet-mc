package xbgd;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

record MealBonus(Kind kind, int tier) {
    enum Kind {
        FISHING(25, 40, 60), SPREAD(4, 8, 10), BREAK(6, 9, 15), TILLING(40, 70, 100),
        STEALTH(25, 40, 60), GIFT(30, 50), DISCOMFORT(180);

        private final int[] amounts;

        Kind(int... amounts) {
            this.amounts = amounts;
        }
    }

    private static final Map<String, MealBonus> CATALOG = load();

    MealBonus {
        if (tier < 1 || tier > kind.amounts.length) throw new IllegalArgumentException("Invalid meal bonus tier");
    }

    int amount() {
        return kind.amounts[tier - 1];
    }

    static MealBonus of(String mealId) {
        return CATALOG.get(mealId);
    }

    private static Map<String, MealBonus> load() {
        try (var reader = new InputStreamReader(Objects.requireNonNull(
                MealBonus.class.getResourceAsStream("/xbgd-meal-bonuses.json")), StandardCharsets.UTF_8)) {
            Map<Kind, List<List<String>>> groups = new Gson().fromJson(reader,
                    new TypeToken<Map<Kind, List<List<String>>>>() {}.getType());
            var result = new HashMap<String, MealBonus>();
            for (var group : groups.entrySet()) {
                for (int index = 0; index < group.getValue().size(); index++) {
                    var bonus = new MealBonus(group.getKey(), index + 1);
                    for (String id : group.getValue().get(index)) {
                        if (result.putIfAbsent(id, bonus) != null)
                            throw new IllegalStateException("Duplicate meal bonus: " + id);
                    }
                }
            }
            return Map.copyOf(result);
        } catch (java.io.IOException ex) {
            throw new ExceptionInInitializerError(ex);
        }
    }
}
