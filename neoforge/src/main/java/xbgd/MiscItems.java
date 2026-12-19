package xbgd;

import com.google.gson.Gson;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import net.minecraft.world.item.Item;

final class MiscItems {
    private record Entry(String id, boolean existing) {}

    static void register() {
        try (var reader = new InputStreamReader(Objects.requireNonNull(
                MiscItems.class.getResourceAsStream("/xbgd-misc-models.json")), StandardCharsets.UTF_8)) {
            for (var entry : new Gson().fromJson(reader, Entry[].class)) {
                if (!entry.existing) Xbgd.ITEMS.registerSimpleItem(entry.id, new Item.Properties());
            }
        } catch (java.io.IOException ex) {
            throw new ExceptionInInitializerError(ex);
        }
    }
}
