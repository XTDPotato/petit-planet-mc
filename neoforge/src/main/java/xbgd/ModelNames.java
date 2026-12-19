package xbgd;

import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

final class ModelNames {
    private static final Map<String, String> NAMES = new HashMap<>();
    static {
        try (var reader = new InputStreamReader(Objects.requireNonNull(
                ModelNames.class.getResourceAsStream("/xbgd-model-names.json")), StandardCharsets.UTF_8)) {
            JsonParser.parseReader(reader).getAsJsonObject().entrySet().forEach(entry ->
                    NAMES.put(entry.getKey(), entry.getValue().getAsString()));
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    static String of(String id) { return NAMES.getOrDefault(id, id); }
}
