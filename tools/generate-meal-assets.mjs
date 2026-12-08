import { mkdirSync, readFileSync, writeFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { spawnSync } from "node:child_process";
import { randomUUID } from "node:crypto";

const root = fileURLToPath(new URL("../", import.meta.url));
const resources = "neoforge/src/main/resources/assets/xbgd";
const directions = ["north", "south", "east", "west", "up", "down"];

function save(path, data) {
  const file = join(root, path);
  mkdirSync(dirname(file), { recursive: true });
  writeFileSync(file, Buffer.isBuffer(data) ? data : JSON.stringify(data, null, 2) + "\n");
}

function png(pixels, size) {
  const ffmpeg = spawnSync("ffmpeg", ["-v", "error", "-f", "rawvideo", "-pixel_format", "rgba",
    "-video_size", `${size}x${size}`, "-i", "pipe:0", "-frames:v", "1", "-threads", "1",
    "-c:v", "png", "-f", "image2pipe", "pipe:1"], { input: pixels });
  if (ffmpeg.status !== 0) throw ffmpeg.error ?? Error(ffmpeg.stderr.toString());
  return ffmpeg.stdout;
}

function paint(pixels, size, x, y, color) {
  const offset = (y * size + x) * 4;
  pixels[offset] = color >> 16 & 255;
  pixels[offset + 1] = color >> 8 & 255;
  pixels[offset + 2] = color & 255;
  pixels[offset + 3] = 255;
}

function graphic(name, pixel) {
  const pixels = Buffer.alloc(32 * 32 * 4);
  for (let y = 0; y < 32; y++) for (let x = 0; x < 32; x++) {
    const color = pixel(x, y);
    if (color !== undefined) paint(pixels, 32, x, y, color);
  }
  save(`${resources}/textures/gui/${name}.png`, png(pixels, 32));
}

const soupPalette = {
  rim: 0xffd777, rimLight: 0xffe6a6, rimShadow: 0xc99243,
  bowl: 0x8e5945, bowlDark: 0x694434, bowlLight: 0xa66d4b,
  broth: 0xffcf73, brothLight: 0xffdf91, brothDark: 0xeaa049,
  cap: 0xa44b18, capLight: 0xc37430, capDark: 0x843913,
  slice: 0xc28449, sliceLight: 0xe4ad68, leaf: 0x59832c,
};
const { rim, rimLight, rimShadow, bowl, bowlDark, bowlLight, broth, brothLight, brothDark,
  cap, capLight, capDark, slice, sliceLight, leaf } = soupPalette;
const ellipse = (x, y, cx, cy, rx, ry) => ((x - cx) / rx) ** 2 + ((y - cy) / ry) ** 2 <= 1;
graphic("mushroom_soup", (x, y) => {
  let color;
  if (ellipse(x, y, 15.5, 18, 14, 12)) color = 0x453325;
  if (ellipse(x, y, 15.5, 18, 12.7, 10.9)) color = y > 26 ? bowlDark : (x + y * 2) % 5 === 0 ? bowlLight : bowl;
  if (ellipse(x, y, 15.5, 13.5, 14, 10.7)) color = 0x51402c;
  if (ellipse(x, y, 15.5, 13.5, 12.8, 9.8)) color = y > 18 ? rimShadow : rimLight;
  if (ellipse(x, y, 15.5, 13.5, 11.2, 8.25)) color = x + y < 24 ? brothLight : broth;
  if (ellipse(x, y, 17, 15.8, 8, 4.4)) color = brothDark;
  if (ellipse(x, y, 18, 14, 5.5, 3.5)) color = capDark;
  if (ellipse(x, y, 18, 13.4, 4.7, 2.6)) color = cap;
  if (ellipse(x, y, 17.2, 12.75, 2.3, 1.05)) color = capLight;
  if (ellipse(x, y, 11, 10.6, 4.6, 1.7)) color = capDark;
  if (ellipse(x, y, 11, 10, 3.8, 1.4)) color = slice;
  if (ellipse(x, y, 10, 9.6, 2, 0.6)) color = sliceLight;
  if ((x === 8 && y === 17) || (x === 9 && y === 18) || (x === 24 && y === 11)
      || (x === 11 && y === 20)) color = leaf;
  return color;
});

const cream = 0xfcf7d7;
const line = (x, y, x0, y0, x1, y1, radius) => {
  const dx = x1 - x0;
  const dy = y1 - y0;
  const t = Math.max(0, Math.min(1, ((x - x0) * dx + (y - y0) * dy) / (dx * dx + dy * dy)));
  return Math.hypot(x - x0 - dx * t, y - y0 - dy * t) <= radius;
};
const symbol = (name, mask, color = cream) => graphic(name, (x, y) => mask(x, y) ? color : undefined);
symbol("utensils", (x, y) => ellipse(x, y, 9, 9, 5, 5.8) ||
  line(x,y,11,12,23,25,2) || line(x,y,8,25,23,10,2) ||
  [0, 4, 8].some(offset => line(x,y,17+offset,11+offset/2,23+offset/2,5+offset,1.3)));
symbol("back", (x, y) => line(x,y,7,15,26,15,2.8) || line(x,y,7,15,15,7,2.5) || line(x,y,7,15,15,23,2.5));
symbol("close", (x,y) => line(x,y,8,8,23,23,2.4) || line(x,y,8,23,23,8,2.4));
symbol("minus", (x,y) => line(x,y,6,15,25,15,3.4));
symbol("empty", (x,y) => Math.abs(x-15) + Math.abs(y-15) <= 10, 0xc9c4ae);
graphic("check", (x,y) => {
  if (line(x,y,8,15,13,21,2) || line(x,y,13,21,24,10,2)) return 0x5d4534;
  if (ellipse(x,y,15.5,15.5,15,15)) return 0xf6d373;
});

const atlas = Buffer.alloc(64 * 64 * 4);
const materials = Object.entries(soupPalette);
for (let y = 0; y < 64; y++) for (let x = 0; x < 64; x++) {
  let color;
  if (y < 32) {
    color = (x + y * 3) % 21 < 3 ? brothLight : (x > 33 && y > 17 ? brothDark : broth);
    if ((x === 7 && y === 13) || (x === 21 && y === 24) || (x === 25 && y === 8)) color = leaf;
  } else if (y < 48) {
    const grain = (x + Math.floor(y / 3)) % 9;
    color = y >= 44 || grain === 0 ? bowlDark : grain === 2 ? bowlLight : bowl;
  } else {
    color = materials[Math.min(materials.length - 1, Math.floor((y - 48) / 8) * 8 + Math.floor(x / 8))][1];
  }
  paint(atlas, 64, x, y, color);
}

const elements = [];
const swatch = (material) => {
  const index = materials.findIndex(([name]) => name === material);
  const u = index % 8 * 2;
  const v = 12 + Math.floor(index / 8) * 2;
  return [u + 0.5, v + 0.5, u + 1.5, v + 1.5];
};
function box(name, from, to, material, detail, tilt) {
  const face = (direction) => ({ texture: "#main", uv: detail?.(direction) ?? swatch(material) });
  const element = { name, from, to, faces: Object.fromEntries(directions.map(direction => [direction, face(direction)])) };
  if (tilt) element.rotation = { axis: "y", angle: tilt, origin: [(from[0]+to[0])/2, from[1], (from[2]+to[2])/2] };
  elements.push(element);
}
function tier(name, radius, chamfer, bottom, top, material, detail) {
  const lo = 8 - radius, hi = 8 + radius;
  for (const [z0,z1,x0,x1] of [[lo,lo+chamfer,lo+chamfer,hi-chamfer],
    [lo+chamfer,hi-chamfer,lo,hi], [hi-chamfer,hi,lo+chamfer,hi-chamfer]]) {
    box(name, [x0,bottom,z0], [x1,top,z1], material, (dir) => detail?.(dir, x0, x1, z0, z1));
  }
}
tier("wooden_foot", 4.2, 1.15, 3.05, 3.65, "bowlDark");
tier("lower_bowl", 5.05, 1.45, 3.65, 4.6, "bowl",
  (dir,x0,x1) => dir === "up" || dir === "down" ? undefined : [x0,9,x1,11.8]);
tier("wooden_bowl", 5.8, 1.65, 4.6, 5.85, "bowl",
  (dir,x0,x1) => dir === "up" || dir === "down" ? undefined : [x0,8,x1,10.8]);
tier("golden_lip", 6, 1.7, 5.85, 6.5, "rim",
  dir => swatch(dir === "up" ? "rimLight" : dir === "down" ? "rimShadow" : "rim"));
tier("broth", 5.1, 1.5, 6.495, 6.535, "broth",
  (dir,x0,x1,z0,z1) => dir === "up" ? [x0-2,z0-2,x1-2,z1-2].map(value => value * 0.65) : undefined);
box("roasted_mushroom", [8.15,6.535,7.5], [11.45,7.18,10.6], "capDark", null, -22.5);
box("mushroom_crown", [8.42,7.18,7.76], [11.18,7.68,10.32], "cap",
  dir => dir === "up" ? swatch("capLight") : undefined, -22.5);
box("mushroom_slice", [4.5,6.535,5.65], [7.77,6.93,7.48], "capDark", null, 22.5);
box("sliced_face", [4.72,6.93,5.81], [7.52,7.16,7.34], "slice",
  dir => dir === "up" ? swatch("sliceLight") : undefined, 22.5);
for (const [x,z] of [[4.15,9.5],[6.1,11.4],[10.8,5.0]]) {
  box("herbs", [x,6.535,z], [x+0.63,6.59,z+0.4], "leaf", null, 22.5);
}

const hand = {
  gui: { rotation: [30, 225, 0], translation: [0, 3, 0], scale: [1, 1, 1] },
  ground: { translation: [0, 3.3, 0], scale: [0.8, 0.8, 0.8] },
  firstperson_righthand: { rotation: [20, 5, 0], translation: [0, 4, 0], scale: [0.67,0.67,0.67] },
  firstperson_lefthand: { rotation: [20, 5, 0], translation: [0, 4, 0], scale: [0.67,0.67,0.67] },
  thirdperson_righthand: { translation: [0, 3, -1], scale: [0.65,0.65,0.65] },
  thirdperson_lefthand: { translation: [0, 3, -1], scale: [0.65,0.65,0.65] },
  fixed: { rotation: [55, 180, 0], translation: [0, 3, 0] },
};
const modelDir = `${resources}/models/item`;
const texDir = `${resources}/textures/item`;
const crabOnly = process.argv.includes("--crab-only");
function saveItem(name, geometry, icon) {
  save(`${modelDir}/${name}_held.json`, geometry);
  save(`${modelDir}/${name}.json`, {
    loader: "neoforge:separate_transforms",
    gui_light: "front",
    textures: { particle: `xbgd:${icon}` },
    base: { parent: `xbgd:item/${name}_held` },
    perspectives: { gui: { parent: "minecraft:item/generated", textures: { layer0: `xbgd:${icon}` } } },
  });
}
function saveSoup() {
  const soupTexture = png(atlas, 64);
  save(`${texDir}/mushroom_soup.png`, soupTexture);
  save(`${texDir}/mushroom_soup_icon.png`, readFileSync(join(root, `${resources}/textures/gui/mushroom_soup.png`)));
  saveItem("mushroom_soup", { textures: { particle: "xbgd:item/mushroom_soup", main: "xbgd:item/mushroom_soup" },
    display: hand, elements }, "item/mushroom_soup_icon");

  const editorElements = elements.map(({ name, from, to, rotation, faces }) => ({
    name, from, to, type: "cube", uuid: randomUUID(), autouv: 0, box_uv: false,
    origin: rotation?.origin ?? [8, 8, 8],
    rotation: [0, rotation?.angle ?? 0, 0],
    faces: Object.fromEntries(directions.map(dir => [dir, { uv: faces[dir].uv.map(value => value * 4), texture: 0 }])),
  }));
  save("models/Java/items/mushroom_soup.bbmodel", {
    meta: { format_version: "4.10", model_format: "java_block", box_uv: false },
    name: "mushroom_soup", resolution: { width: 64, height: 64 },
    elements: editorElements, outliner: editorElements.map(e => e.uuid),
    display: hand, textures: [{ name: "mushroom_soup.png", id: "0", uuid: randomUUID(), mode: "bitmap",
      width: 64, height: 64, uv_width: 64, uv_height: 64, source: `data:image/png;base64,${soupTexture.toString("base64")}` }],
  });
}

function convert(name, model, texture, display, iconFile) {
  const source = JSON.parse(readFileSync(join(root, model), "utf8"));
  const translate = vector => vector.map(value => value + 8);
  const byId = new Map(source.elements.filter(cube => cube.type === "cube" && cube.faces).map(cube => {
    const faces = {};
    for (const dir of directions) {
      if (cube.faces[dir]?.texture !== 0) continue;
      faces[dir] = { texture: "#main", uv: cube.faces[dir].uv.map(value => value / 4) };
    }
    const axes = ["x", "y", "z"];
    const index = cube.rotation.reduce((best, value, i) =>
      Math.abs(value) > Math.abs(cube.rotation[best]) ? i : best, 0);
    const angle = Math.max(-45, Math.min(45, Math.round(cube.rotation[index] / 22.5) * 22.5));
    const result = { name: cube.name, from: translate(cube.from), to: translate(cube.to), faces };
    if (angle !== 0) result.rotation = { origin: translate(cube.origin), axis: axes[index], angle };
    return [cube.uuid, result];
  }));
  const cubes = [...byId.values()];
  const textures = { main: `xbgd:item/${name}`, particle: "#main" };
  saveItem(name, { textures, display, elements: cubes }, `item/${name}_icon`);
  save(`${texDir}/${name}_icon.png`, readFileSync(join(root, iconFile)));
  save(`${texDir}/${name}.png`, readFileSync(join(root, texture)));
  if (name === "sea_tongs") {
    const byName = new Map(cubes.map(cube => [cube.name, cube]));
    const elementById = new Map(source.elements.map(element => [element.uuid, element]));
    const groups = new Map(source.groups.map(group => [group.uuid, group.name]));
    for (const part of source.outliner[0].children) {
      const group = typeof part === "string" ? null : groups.get(part.uuid);
      if (!group?.endsWith("_jaw")) continue;
      save(`${modelDir}/sea_tongs_${group}.json`, { textures,
        elements: part.children.map(id => byName.get(elementById.get(id).name)) });
    }
    save(`${modelDir}/sea_tongs_hinge.json`, { textures, elements: [byName.get("hinge_pin")] });
  }
  if (name === "shore_crab_specimen") {
    const groups = new Map(source.groups.map(group => [group.uuid, group]));
    const pivots = {};
    function saveParts(node) {
      const group = groups.get(node.uuid);
      const elements = node.children.filter(child => typeof child === "string").map(id => byId.get(id));
      if (elements.length) {
        save(`${modelDir}/shore_crab/${group.name}.json`, { textures, elements });
        pivots[group.name] = group.origin.map(value => Math.round(value * 10000) / 10000);
      }
      for (const child of node.children) if (typeof child !== "string") saveParts(child);
    }
    saveParts(source.outliner[0]);
    save(`${resources}/animation/shore_crab_pivots.json`, pivots);
  }
}
if (!crabOnly) saveSoup();
if (!crabOnly) convert("sea_tongs", "models/Bedrock/items/sea_tongs/sea_tongs.bbmodel", "textures/items/sea_tongs_texture.png", {
  ...hand, gui: { rotation: [0, 0, -35], scale: [0.8, 0.8, 0.8] },
  firstperson_righthand: { rotation: [34, 1, -47], translation: [-1, 1, 0], scale: [0.93,0.93,0.93] },
  firstperson_lefthand: { rotation: [34, 1, -47], translation: [-1, 1, 0], scale: [0.93,0.93,0.93] },
}, "textures/items/sea_tongs_icon.png");
convert("shore_crab_specimen", "models/Bedrock/entities/shore_crab/shore_crab_specimen.bbmodel", "textures/entities/shore_crab.png", hand,
  "textures/items/shore_crab_icon.png");
