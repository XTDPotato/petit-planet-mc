package xbgd;

import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;

final class PlantCatalog {
    private static final Map<String,Integer> qualities = new LinkedHashMap<>();
    static final java.util.List<String> crops = new java.util.ArrayList<>();
    static {
        try (var reader = new InputStreamReader(Objects.requireNonNull(
                PlantCatalog.class.getResourceAsStream("/xbgd-plants.json")), StandardCharsets.UTF_8)) {
            for (var entry : JsonParser.parseReader(reader).getAsJsonArray()) {
                var plant = entry.getAsJsonObject();
                qualities.put(plant.get("id").getAsString(), plant.get("quality").getAsInt());
                if ("CROP".equals(plant.get("category").getAsString())) crops.add(plant.get("id").getAsString());
            }
        } catch (IOException exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }

    static void register() {
        qualities.forEach((id, quality) -> {
            if (OrchardTree.TREES.containsKey(id) || id.equals("tomato") || id.equals(WeedPatch.ITEM_ID)) return;
            var rarity = switch (quality) {
                case 4, 3 -> Rarity.EPIC;
                case 2 -> Rarity.RARE;
                default -> Rarity.COMMON;
            };
            Xbgd.ITEMS.registerSimpleItem(id, new Item.Properties().rarity(rarity));
        });
    }

    static int quality(ItemStack stack) {
        var key = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return key.getNamespace().equals(Xbgd.ID) ? qualities.getOrDefault(key.getPath(), -1) : -1;
    }

    static boolean contains(ItemStack stack) {
        return quality(stack) >= 0 && !stack.is(WeedPatch.ITEM.get());
    }

    static int crop(ItemStack stack) {
        var id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return id.getNamespace().equals(Xbgd.ID) ? crops.indexOf(id.getPath()) : -1;
    }

    static ItemStack variant(int family, int variant) {
        return new ItemStack(BuiltInRegistries.ITEM.get(Xbgd.id(crops.get(family * 5 + variant))));
    }
}
