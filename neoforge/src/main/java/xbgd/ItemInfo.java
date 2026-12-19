package xbgd;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

record ItemInfo(String category, String description, String acquireMethod, String foodTraits,
                String cuisine, String effect) {
    private static final Map<String, ItemInfo> RECORDS;
    static {
        try (var reader = new InputStreamReader(ItemInfo.class.getResourceAsStream("/xbgd-item-info.json"),
                StandardCharsets.UTF_8)) {
            RECORDS = new Gson().fromJson(reader, new TypeToken<Map<String,ItemInfo>>() {}.getType());
        } catch (java.io.IOException ex) { throw new ExceptionInInitializerError(ex); }
    }
    private static final ItemInfo UNKNOWN = new ItemInfo("", "", "", "", "", "");
    static ItemInfo of(ItemStack stack) {
        var fish = AquaticCatalog.of(stack);
        if (fish != null) {
            String water = fish.sea() ? "sea" : "river";
            return new ItemInfo(Component.translatable("detail.xbgd.fish.category",
                    Component.translatable("detail.xbgd.fish." + water)).getString(),
                    Component.translatableWithFallback("detail.xbgd.fish." + fish.id(),
                            Component.translatable("detail.xbgd.fish.description." + water, stack.getHoverName()).getString()).getString(),
                    Component.translatable("detail.xbgd.fish.method").getString() + "\n"
                            + Component.translatable(fish.sea() ? "detail.xbgd.fish.sea_method" : "detail.xbgd.fish.river_method").getString(),
                    "", "", "");
        }
        var shore = ShoreSpecies.of(stack);
        if (shore != null) return new ItemInfo(
                shore.category().getString(),
                Component.translatableWithFallback("detail.xbgd." + shore.id,
                        Component.translatable("detail.xbgd.shore.description." + shore.habitat(),
                                stack.getHoverName()).getString()).getString(),
                Component.translatable(shore.habitatKey()).getString(), "", "", "");
        if (ShoreCrab.isSpecimen(stack)) return new ItemInfo(
                Component.translatable("detail.xbgd.item.specimen.category").getString(),
                Component.translatable("detail.xbgd.item.specimen.description").getString(),
                Component.translatable("detail.xbgd.item.specimen.acquireMethod").getString(), "", "", "");
        var id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (!Xbgd.ID.equals(id.getNamespace())) return UNKNOWN;
        String key = "detail.xbgd.item." + id.getPath() + ".";
        var furniture=Furniture.get(stack);
        if (furniture!=null)
            return new ItemInfo(furniture.kind(), furniture.label()+"\n"+furniture.recipe()+"\n"+
                    Component.translatable("detail.xbgd.furniture_description").getString(),
                    Component.translatable("detail.xbgd.star_drift").getString(), "", "", "");
        var plan=Furniture.card(stack);
        if (plan!=null) return new ItemInfo(Component.translatable("item.xbgd.idea_card").getString(),
                plan.label()+"\n"+plan.recipe()+"\n制作后保留创想卡。",Component.translatable("detail.xbgd.idea_source").getString(),"","","");
        if (stack.is(Xbgd.RECIPE_CARD.get()) || stack.is(Xbgd.IDEA_CARD.get()))
            return new ItemInfo(Component.translatable("item.xbgd." + id.getPath()).getString(),
                    stack.getHoverName().getString(), Component.translatable(stack.is(Xbgd.IDEA_CARD.get())
                            ? "detail.xbgd.idea_source" : "detail.xbgd.star_flight").getString(),
                    "", "", "");
        if (StarRewards.isStar(stack))
            return new ItemInfo(Component.translatable(key + "category").getString(),
                    Component.translatable(key + "description").getString(),
                    Component.translatable(key + "acquireMethod").getString(), "", "", "");
        var data = RECORDS.get(id.getPath());
        if (data == null) return UNKNOWN;
        return new ItemInfo(FoodDetails.text(key + "category", data.category),
                FoodDetails.text(key + "description", data.description),
                FoodDetails.text(key + "acquireMethod", data.acquireMethod),
                FoodDetails.text(key + "foodTraits", data.foodTraits),
                FoodDetails.text(key + "cuisine", data.cuisine),
                FoodDetails.text(key + "effect", data.effect));
    }

    static boolean isVegetable(ItemStack stack) {
        return "蔬菜".equals(raw(stack).category);
    }

    static boolean hasHexiaRegion(ItemStack stack) {
        return raw(stack).cuisine.startsWith("禾夏");
    }

    static boolean isIslandSpecialty(ItemStack stack) {
        return raw(stack).cuisine.endsWith("星屿特产");
    }

    private static ItemInfo raw(ItemStack stack) {
        var id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return Xbgd.ID.equals(id.getNamespace()) ? RECORDS.getOrDefault(id.getPath(), UNKNOWN) : UNKNOWN;
    }
    ItemInfo {
        category = java.util.Objects.toString(category,"");
        description = java.util.Objects.toString(description,"");
        acquireMethod = java.util.Objects.toString(acquireMethod,"");
        foodTraits = java.util.Objects.toString(foodTraits,"");
        cuisine = java.util.Objects.toString(cuisine,"");
        effect = java.util.Objects.toString(effect,"");
    }
    String type(ItemStack stack) {
        if (!category.isBlank()) return category;
        return Component.translatable(MealState.Meal.of(stack) != null
                ? "screen.xbgd.item_info.food" : "screen.xbgd.item_info.item").getString();
    }

    String source() {
        return acquireMethod.isBlank() ? Component.translatable("screen.xbgd.item_info.unknown").getString() : acquireMethod;
    }

    List<String> traitLabels() {
        return foodTraits.isBlank() ? List.of() : List.of(foodTraits.split("\\R|\\s{2,}"));
    }
}
