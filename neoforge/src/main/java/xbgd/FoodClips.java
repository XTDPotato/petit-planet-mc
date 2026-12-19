package xbgd;

import com.google.gson.JsonParser;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/** Samples the uniform scale channel of our exported Bedrock food bone. */
final class FoodClips {
    private static final Map<String, Map<String, float[][]>> cache = new HashMap<>();

    static float scale(ItemStack stack, String clip, float age, float fallback) {
        var id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (!id.getNamespace().equals(Xbgd.ID)) return fallback;
        var keys = cache.computeIfAbsent(id.getPath(), FoodClips::read).get(clip);
        if (keys == null) return fallback;
        for (int i = 1; i < keys.length; i++) {
            if (age > keys[i][0]) continue;
            float t = Mth.clamp((age - keys[i-1][0]) / (keys[i][0] - keys[i-1][0]), 0, 1);
            return Math.max(0, Mth.catmullrom(t, keys[Math.max(0,i-2)][1], keys[i-1][1],
                    keys[i][1], keys[Math.min(i+1,keys.length-1)][1]));
        }
        return keys[keys.length-1][1];
    }

    private static Map<String, float[][]> read(String id) {
        var result = new HashMap<String, float[][]>();
        var stream = FoodClips.class.getResourceAsStream("/assets/xbgd/animations/foods/"+ModelNames.of(id)+".animation.json");
        if (stream == null) return result;
        try (var reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            var clips = JsonParser.parseReader(reader).getAsJsonObject().getAsJsonObject("animations");
            for (var clip : clips.entrySet()) {
                var channel = clip.getValue().getAsJsonObject().getAsJsonObject("bones")
                        .getAsJsonObject("food").getAsJsonObject("scale");
                var keys = channel.entrySet().stream().map(k -> new float[]{Float.parseFloat(k.getKey()),
                        k.getValue().getAsJsonObject().getAsJsonArray("post").get(0).getAsFloat()})
                        .sorted(java.util.Comparator.comparingDouble(k -> k[0])).toArray(float[][]::new);
                result.put(clip.getKey().substring(clip.getKey().lastIndexOf('.')+1),keys);
            }
            return result;
        } catch (java.io.IOException ex) {
            throw new IllegalStateException("Cannot load food animation: " + id, ex);
        }
    }
}
