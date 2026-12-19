package xbgd;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Objects;
import net.minecraft.world.phys.Vec3;

record AquaticDisplay(double[] mouth, double length, double belly) {
    private static final Map<String, AquaticDisplay> MODELS = load();

    private static Map<String, AquaticDisplay> load() {
        try (var reader = new InputStreamReader(Objects.requireNonNull(
                AquaticDisplay.class.getResourceAsStream("/xbgd-aquatic-display.json")), StandardCharsets.UTF_8)) {
            return Map.copyOf(new Gson().fromJson(reader, new TypeToken<Map<String, AquaticDisplay>>() {}.getType()));
        } catch (java.io.IOException ex) {
            throw new ExceptionInInitializerError(ex);
        }
    }

    static AquaticDisplay of(AquaticCatalog fish) { return MODELS.get(fish.id()); }

    Vec3 mouthContact() { return new Vec3(mouth[0], mouth[1], mouth[2]); }
}
