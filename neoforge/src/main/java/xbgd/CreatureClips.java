package xbgd;

import com.google.gson.Gson;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import net.minecraft.util.Mth;

final class CreatureClips {
    private record File(Map<String, Clip> animations) {}
    private record Clip(boolean loop, Map<String, Bone> bones) {}
    private record Bone(TreeMap<Float, float[]> rotation, TreeMap<Float, float[]> position) {}

    private static final Map<String, Clip> CLIPS = new java.util.HashMap<>(load("creature_locomotion"));

    static {
        CLIPS.putAll(load("insect_net"));
        CLIPS.putAll(load("shore_inspection"));
        CLIPS.putAll(load("shore_prawn"));
        CLIPS.putAll(load("shore_urchin"));
        CLIPS.putAll(load("exhaustion"));
        CLIPS.putAll(load("shore_knockdown"));
        CLIPS.putAll(load("planet_pick"));
        CLIPS.putAll(load("crop_wind"));
    }

    private static Map<String, Clip> load(String name) {
        var resource = "/assets/xbgd/animation/" + name + ".animation.json";
        try (var reader = new InputStreamReader(Objects.requireNonNull(
                CreatureClips.class.getResourceAsStream(resource)), StandardCharsets.UTF_8)) {
            return new Gson().fromJson(reader, File.class).animations;
        } catch (java.io.IOException e) {
            throw new IllegalStateException(resource, e);
        }
    }

    static float rotation(String clip, String bone, float phase, int axis) {
        return sample(clip, bone, phase, axis, false);
    }

    static float position(String clip, String bone, float phase, int axis) {
        return sample(clip, bone, phase, axis, true);
    }

    private static float sample(String clip, String bone, float phase, int axis, boolean position) {
        var definition = CLIPS.get(clip);
        var track = definition.bones.get(bone);
        if (track == null) return 0;
        var channel = position ? track.position : track.rotation;
        if (channel == null || channel.isEmpty()) return 0;
        float time = definition.loop ? phase - (float)Math.floor(phase) : Math.clamp(phase, 0, 1);
        var a = channel.floorEntry(time);
        if (a == null) return channel.firstEntry().getValue()[axis];
        var b = channel.higherEntry(time);
        if (b == null || a.getKey() == time) return a.getValue()[axis];
        float mix = (time - a.getKey()) / (b.getKey() - a.getKey());
        return Mth.lerp(mix, a.getValue()[axis], b.getValue()[axis]);
    }
}
