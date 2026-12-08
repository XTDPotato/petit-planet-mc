import { spawnSync } from "node:child_process";
import { mkdirSync, writeFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import { join } from "node:path";

const source = process.argv[2];
if (!source) throw new Error("Pass the reference wheel screenshot");
const output = fileURLToPath(new URL("../neoforge/src/main/resources/assets/xbgd/textures/gui/wheel/", import.meta.url));
mkdirSync(output, { recursive: true });
const centers = {
  fishing: [1920, 695], axe: [2243, 815], tongs: [2415, 1115], net: [2370, 1455],
  water: [2094, 1676], shovel: [1745, 1676], roller: [1484, 1457], empty: [1424, 1115],
  hand: [1593, 818],
};
function ffmpeg(args, input) {
  const result = spawnSync("ffmpeg", ["-v", "error", ...args], { input, maxBuffer: 4 * 1024 * 1024 });
  if (result.status !== 0) throw result.error ?? Error(result.stderr.toString());
  return result.stdout;
}
function png(name, pixels, size) {
  writeFileSync(join(output, `${name}.png`), ffmpeg(["-f", "rawvideo", "-pixel_format", "rgba",
    "-video_size", `${size}x${size}`, "-i", "pipe:0", "-frames:v", "1", "-threads", "1",
    "-c:v", "png", "-f", "image2pipe", "pipe:1"], pixels));
}
// Isolate the warm brown silhouettes, then add a one-pixel cream outline.
for (const [name, [cx, cy]] of Object.entries(centers)) {
  const raw = ffmpeg(["-i", source, "-vf", `crop=176:176:${cx - 88}:${cy - 88},scale=30:30:flags=area`,
    "-frames:v", "1", "-pix_fmt", "rgb24", "-f", "rawvideo", "pipe:1"]);
  const mask = Array.from({ length: 32 * 32 }, (_, index) => {
    const x = index % 32 - 1, y = Math.floor(index / 32) - 1;
    if (x < 0 || y < 0 || x >= 30 || y >= 30 || Math.hypot(x - 14.5, y - 14.5) > 15.7) return false;
    const offset = (y * 30 + x) * 3;
    const [r, g, b] = raw.subarray(offset, offset + 3);
    if (name === "empty") return r < 224 && r > b + 12 && g > b + 8;
    return r < (name === "hand" ? 202 : 165) && r > b + 18 && g > b + 5;
  });
  const pixels = Buffer.alloc(32 * 32 * 4);
  for (let y = 0; y < 32; y++) for (let x = 0; x < 32; x++) {
    let color;
    if (mask[y * 32 + x]) color = name === "empty" ? [176, 170, 142, 255]
      : name === "hand" ? [155, 134, 86, 255] : [92, 70, 47, 255];
    else if ([-1, 0, 1].some(dy => [-1, 0, 1].some(dx =>
      x + dx >= 0 && x + dx < 32 && y + dy >= 0 && y + dy < 32 && mask[(y + dy) * 32 + x + dx]))) {
      color = [252, 247, 215, 255];
    } else continue;
    pixels.set(color, (y * 32 + x) * 4);
  }
  png(name, pixels, 32);
}
