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

    record Catch(float scale, float toHand, float pocketPose) {
        private static final Catch NONE = new Catch(0, 0, 0);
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
        float[] frame = interpolate(CLIPS.get(profile).get(clip), progress);
        if (caught) {
            float toHand = MealArt.smooth((obtainTime - 0.98f) / 0.08f);
            float pocketPose = MealArt.smooth((obtainTime - 1.09f) / 0.13f)
                    * (1 - MealArt.smooth((obtainTime - 1.35f) / 0.13f));
            float scale = (float) motion.caughtSize() / ShoreCrab.REFERENCE_SIZE;
            scale *= 1 - MealArt.smooth((obtainTime - 1.22f) / 0.13f);
            if (pocketPose > 0) {
                frame = frame.clone();
                frame[4] = Mth.lerp(pocketPose, frame[4], first ? 67 : -9);
                frame[5] = Mth.lerp(pocketPose, frame[5], first ? 0 : -8);
                frame[6] = Mth.lerp(pocketPose, frame[6], first ? -4 : 3);
            }
            catchPose = new Catch(scale, toHand, pocketPose);
        }
        return new Sample(frame, catchPose);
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
