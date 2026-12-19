package xbgd;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;

record FoodDetails(String description, String number, String category, String kind, String difficulty,
        String cookware, String ingredients, String traits, String seasoning, String cookingTime,
        String effect, String effectSummary, String source, String cuisine, String group, String price,
        String collectionPoints, String version, String recipeSource, String recipeRarity, String recipePrice) {
    private static final Map<String, FoodDetails> RECORDS = load();

    private static Map<String, FoodDetails> load() {
        try (var reader = new InputStreamReader(FoodDetails.class.getResourceAsStream("/xbgd-food-details.json"),
                StandardCharsets.UTF_8)) {
            return new Gson().fromJson(reader, new TypeToken<Map<String, FoodDetails>>() {}.getType());
        } catch (java.io.IOException ex) {
            throw new ExceptionInInitializerError(ex);
        }
    }

    static FoodDetails of(ItemStack stack) {
        var id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        var data = Xbgd.ID.equals(id.getNamespace()) ? RECORDS.get(id.getPath()) : null;
        if (data == null) return null;
        String key = "detail.xbgd.food." + id.getPath() + ".";
        return new FoodDetails(
                text(key + "description", data.description), data.number, text(key + "category", data.category),
                text(key + "kind", data.kind), text(key + "difficulty", data.difficulty),
                text(key + "cookware", data.cookware), text(key + "ingredients", data.ingredients),
                text(key + "traits", data.traits), text(key + "seasoning", data.seasoning),
                text(key + "cookingTime", data.cookingTime), text(key + "effect", data.effect),
                text(key + "effectSummary", data.effectSummary), text(key + "source", data.source),
                text(key + "cuisine", data.cuisine), text(key + "group", data.group), data.price,
                data.collectionPoints, data.version, text(key + "recipeSource", data.recipeSource),
                data.recipeRarity, data.recipePrice);
    }

    static String text(String key, String original) {
        return original == null || original.isBlank() ? original : Language.getInstance().getOrDefault(key, original);
    }

    static boolean hasHexiaCuisine(ItemStack stack) {
        var id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        var data = Xbgd.ID.equals(id.getNamespace()) ? RECORDS.get(id.getPath()) : null;
        return data != null && "禾夏风味".equals(data.cuisine);
    }

    List<String> traitLabels() {
        return traits == null || traits.isBlank() ? List.of() : List.of(traits.split("\\R|、"));
    }

    record Row(String label, String value) {}

    List<Row> rows() {
        var rows = new ArrayList<Row>();
        add(rows, "category", category);
        add(rows, "difficulty", difficulty);
        add(rows, "cookware", cookware);
        add(rows, "ingredients", ingredients);
        add(rows, "seasoning", seasoning);
        add(rows, "cooking_time", cookingTime);
        String effectText = effectSummary == null ? effect : effect + "\n" + effectSummary;
        add(rows, "effect", effectText);
        add(rows, "group", group);
        add(rows, "price", price == null ? null : Component.translatable("screen.xbgd.item_info.coins", price).getString());
        add(rows, "points", collectionPoints);
        add(rows, "number", number);
        add(rows, "version", version);
        add(rows, "recipe_source", recipeSource);
        add(rows, "recipe_rarity", recipeRarity);
        add(rows, "recipe_price", recipePrice == null ? null
                : Component.translatable("screen.xbgd.item_info.coins", recipePrice).getString());
        return rows;
    }

    private static void add(List<Row> rows, String label, String value) {
        if (value != null && !value.isBlank()) rows.add(new Row("screen.xbgd.item_info." + label, value));
    }
}
