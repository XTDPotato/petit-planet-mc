package xbgd;

import com.google.gson.JsonParser;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.util.Mth;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

final class TongsClips {
    private static final Map<String, Map<String, float[][]>> CLIPS = load();

    record Catch(float scale, float toHand, float pocketPose, boolean variant, ShoreSpecies species, float ticks,
                 float airHeight, float airSpin, ShoreInspection inspection) {
        private static final Catch NONE = new Catch(0, 0, 0, false, null, 0, 0, 0, ShoreInspection.NONE);
    }

    record Sample(float[] frame, Catch catchPose) {
        float at(int index) { return frame[index + 1]; }

        Sample drawPose(float raised) {
            float[] pose = frame.clone();
            for (int index = 1; index <= 6; index++) pose[index] *= raised;
            return new Sample(pose, catchPose);
        }
    }

    static Sample sample(PlayerSkin.Model skin, boolean first, TongsMotion motion, double now) {
        String profile = (skin == PlayerSkin.Model.SLIM ? "alex" : "steve") + (first ? "_first" : "_third");
        String clip = "held_idle";
        float progress = 0;
        float obtainTime = 0;
        boolean caught = false;
        if (motion != null) {
            if (motion.released() && now >= motion.release()) {
                double elapsed = now - motion.release();
                caught = motion.caughtSize() > 0 && elapsed >= TongsMotion.CLOSE_TICKS;
                if (motion.caughtSize() > 0 && elapsed >= TongsMotion.LIFT_TICKS) {
                    clip = "catch_obtain";
                    progress = (float) (elapsed - TongsMotion.LIFT_TICKS) / (TongsMotion.SUCCESS_TICKS - TongsMotion.LIFT_TICKS);
                    obtainTime = progress * 1.48f;
                } else {
                    clip = "catch_release";
                    if (elapsed <= TongsMotion.CLOSE_TICKS) {
                        progress = (float) (elapsed / TongsMotion.CLOSE_TICKS * 0.19 / 0.82);
                    } else if (motion.caughtSize() > 0) {
                        progress = (float) ((0.19 + (elapsed - TongsMotion.CLOSE_TICKS)
                                / (TongsMotion.LIFT_TICKS - TongsMotion.CLOSE_TICKS) * 0.14) / 0.82);
                    } else {
                        progress = (float) ((0.19 + (elapsed - TongsMotion.CLOSE_TICKS)
                                / (TongsMotion.MISS_TICKS - TongsMotion.CLOSE_TICKS) * 0.63) / 0.82);
                    }
                }
            } else if (now < motion.ready() + TongsMotion.READY_TICKS) {
                clip = "ready";
                progress = (float) (now - motion.ready()) / TongsMotion.READY_TICKS;
            } else {
                clip = "aim_idle";
            }
        }
        Catch catchPose = Catch.NONE;
        if (caught && motion.inspecting() && now >= motion.release() + TongsMotion.LIFT_TICKS)
            return inspection(profile, motion, now);
        float[] frame = interpolate(CLIPS.get(profile).get(clip), progress);
        if (caught) {
            float toHand = MealArt.smooth((obtainTime - 0.98f) / 0.08f);
            float pocketPose = MealArt.smooth((obtainTime - 1.09f) / 0.13f)
                    * (1 - MealArt.smooth((obtainTime - 1.35f) / 0.13f));
            var species = ShoreSpecies.byId(motion.caughtSpecies());
            float scale = species != null && species.min() == 0 ? 1
                    : (float) motion.caughtSize() / (species == null ? ShoreCrab.REFERENCE_SIZE : species.referenceSize());
            scale *= 1 - MealArt.smooth((obtainTime - 1.22f) / 0.13f);
            if (pocketPose > 0) {
                frame = frame.clone();
                frame[4] = Mth.lerp(pocketPose, frame[4], first ? 67 : -9);
                frame[5] = Mth.lerp(pocketPose, frame[5], first ? 0 : -8);
                frame[6] = Mth.lerp(pocketPose, frame[6], first ? -4 : 3);
            }
            catchPose = new Catch(scale, toHand, pocketPose, motion.caughtVariant(), species,
                    (float) (now - motion.release() - TongsMotion.CLOSE_TICKS), 0, 0, ShoreInspection.NONE);
        }
        return new Sample(frame, catchPose);
    }

    private static Sample inspection(String profile, TongsMotion motion, double now) {
        var kind = motion.inspection();
        float elapsed = (float) (now - motion.release() - TongsMotion.LIFT_TICKS);
        float phase = Math.clamp(elapsed / (kind.dialogAt - TongsMotion.LIFT_TICKS), 0, 1);
        String clip = kind == ShoreInspection.SHELL ? "animation.shore_inspection.shell" : "animation.shore_inspection.crab";
        var clips = CLIPS.get(profile);
        // Start from the ordinary clamp and use the same hand and tool pivots during the close-up.
        float[] frame = interpolate(clips.get("catch_obtain"), .25f * MealArt.smooth(elapsed / 7f)).clone();
        for (int axis = 0; axis < 3; axis++) {
            frame[1 + axis] += CreatureClips.rotation(clip, "right_arm", phase, axis);
            frame[4 + axis] += CreatureClips.rotation(clip, "left_arm", phase, axis);
            frame[7 + axis] += CreatureClips.rotation(clip, "tongs", phase, axis);
        }
        frame[13] += CreatureClips.rotation(clip, "torso", phase, 0);
        frame[18] = CreatureClips.rotation(clip, "jaws", phase, 0);
        float exit = motion.finishAt() == 0 ? 0 : MealArt.smooth((float) (now - motion.finishAt()) / ShoreInspection.EXIT_TICKS);
        var idle = clips.get("held_idle")[0];
        for (int i = 1; i < frame.length; i++) frame[i] = Mth.lerp(exit, frame[i], idle[i]);
        var species = ShoreSpecies.byId(motion.caughtSpecies());
        float scale = species != null && species.min() == 0 ? 1
                : (float) motion.caughtSize() / (species == null ? ShoreCrab.REFERENCE_SIZE : species.referenceSize());
        float presentation = Mth.lerp(MealArt.smooth(elapsed / 12f), 1, kind == ShoreInspection.SHELL ? 1.7f : 1.55f);
        return new Sample(frame, new Catch(scale * presentation * (1 - exit), 0, 0, motion.caughtVariant(), species,
                elapsed + TongsMotion.LIFT_TICKS - TongsMotion.CLOSE_TICKS,
                CreatureClips.position(clip, "specimen", phase, 1) / 16f,
                CreatureClips.rotation(clip, "specimen", phase, 2), kind));
    }

    private static float[] interpolate(float[][] frames, float progress) {
        float time = Mth.clamp(progress, 0, 1) * frames[frames.length - 1][0];
        int lower = 0;
        int upper = frames.length - 1;
        while (upper - lower > 1) {
            int mid = (lower + upper) / 2;
            if (frames[mid][0] <= time) lower = mid;
            else upper = mid;
        }
        float[] a = frames[lower];
        float[] b = frames[upper];
        if (a == b || time == a[0]) return a;
        if (time == b[0]) return b;
        float fraction = (time - a[0]) / (b[0] - a[0]);
        float[] result = new float[a.length];
        for (int i = 0; i < a.length; i++) result[i] = Mth.lerp(fraction, a[i], b[i]);
        return result;
    }

    private static Map<String, Map<String, float[][]>> load() {
        var profiles = new HashMap<String, Map<String, float[][]>>();
        var stream = Objects.requireNonNull(TongsClips.class.getResourceAsStream("/assets/xbgd/animation/sea_tongs.json"));
        try (var reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            JsonParser.parseReader(reader).getAsJsonObject().entrySet().forEach(profile -> {
                var clips = new HashMap<String, float[][]>();
                profile.getValue().getAsJsonObject().entrySet().forEach(clip -> {
                    var keys = clip.getValue().getAsJsonArray();
                    float[][] frames = new float[keys.size()][];
                    for (int i = 0; i < keys.size(); i++) {
                        var key = keys.get(i).getAsJsonArray();
                        frames[i] = new float[key.size()];
                        for (int j = 0; j < key.size(); j++) frames[i][j] = key.get(j).getAsFloat();
                    }
                    clips.put(clip.getKey(), frames);
                });
                profiles.put(profile.getKey(), clips);
            });
        } catch (java.io.IOException exception) {
            throw new IllegalStateException("Could not load tongs animation", exception);
        }
        return profiles;
    }
}
