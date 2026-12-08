import { mkdirSync, readFileSync, writeFileSync } from "node:fs";
import { dirname } from "node:path";
import { fileURLToPath } from "node:url";

const project = new URL("../", import.meta.url);
const profile = {};
for (const skin of ["steve", "alex"]) {
  for (const view of ["first", "third"]) {
    const file = new URL(`preview/shore_crab_tongs_${skin}_${view}.bbmodel`, project);
    const model = JSON.parse(readFileSync(file, "utf8"));
    const clips = {};
    for (const clip of model.animations) {
      const name = clip.name.split(".").at(-1);
      if (!["held_idle", "ready", "aim_idle", "catch_release", "catch_obtain"].includes(name)) continue;
      const tracks = Object.fromEntries(Object.values(clip.animators).map(track => [track.name, track.keyframes]));
      const channels = [
        ["rightArm", "rotation"], ["leftArm", "rotation"], ["rightItem", "rotation"],
        ["rightItem", "position"], ["waist", "rotation"], ["left_jaw", "rotation"],
      ];
      const keys = channels.map(([bone, channel]) =>
        (tracks[bone] ?? []).filter(key => key.channel === channel).sort((a, b) => a.time - b.time));
      const times = [...new Set([0, clip.length, ...keys.flatMap(track => track.map(key => key.time))])]
        .filter(time => time <= clip.length).sort((a, b) => a - b);
      clips[name] = times.map(time => [time, ...keys.flatMap(track => sample(track, time))]);
    }
    profile[`${skin}_${view}`] = clips;
  }
}

function sample(keys, time) {
  if (!keys.length) return [0, 0, 0];
  const after = keys.findIndex(key => key.time > time);
  const from = keys[after < 0 ? keys.length - 1 : Math.max(after - 1, 0)];
  const to = keys[after] ?? from;
  const t = to === from ? 0 : (time - from.time) / (to.time - from.time);
  const point = key => key.data_points[0];
  return ["x", "y", "z"].map(axis => {
    const start = Number(point(from)[axis]);
    return Number((start + (Number(point(to)[axis]) - start) * t).toFixed(5));
  });
}

const output = new URL("neoforge/src/main/resources/assets/xbgd/animation/sea_tongs.json", project);
mkdirSync(dirname(fileURLToPath(output)), { recursive: true });
writeFileSync(output, JSON.stringify(profile) + "\n");
