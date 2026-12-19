package xbgd;

import com.google.gson.JsonParser;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

final class KeyboardIcons {
    static final int HEIGHT = 16;

    record Icon(ResourceLocation texture, int width) {
        void draw(GuiGraphics gui, int x, int y) {
            gui.blit(texture, x, y, 0, 0, width, HEIGHT, width, HEIGHT);
        }
    }

    private static final Map<Integer, Icon> ICONS = loadIcons();

    private KeyboardIcons() {}

    static Icon get(int code) {
        return ICONS.get(code);
    }

    private static Map<Integer, Icon> loadIcons() {
        var stream = Objects.requireNonNull(KeyboardIcons.class.getResourceAsStream("/xbgd-key-widths.json"));
        try (var reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            Map<Integer, Icon> icons = new HashMap<>();
            for (var entry : JsonParser.parseReader(reader).getAsJsonObject().entrySet()) {
                int code = Integer.parseInt(entry.getKey());
                icons.put(code, new Icon(Xbgd.id("textures/gui/guide/keys/" + code + ".png"),
                        entry.getValue().getAsInt()));
            }
            return Map.copyOf(icons);
        } catch (IOException error) {
            throw new IllegalStateException("Could not load keyboard icons", error);
        }
    }
}
