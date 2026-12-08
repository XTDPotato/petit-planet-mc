import { randomUUID } from "node:crypto";
import { spawnSync } from "node:child_process";
import { mkdirSync, readFileSync, writeFileSync } from "node:fs";
import { dirname, join, resolve } from "node:path";
import { crab, easeInspect, inspectMotion, inspectStowScale } from "../models/Bedrock/entities/shore_crab/shore_crab.mjs";
import { catchObtainScale, motion } from "../models/Bedrock/items/sea_tongs/sea_tongs_control.mjs";

const output = resolve(process.argv[2] ?? ".");
const assets = "models/Bedrock/entities/shore_crab";
const texturePath = "textures/entities/shore_crab.png";
const source = (path) => JSON.parse(readFileSync(path, "utf8"));
function save(path, data) {
  const file = join(output, path);
  mkdirSync(dirname(file), { recursive: true });
  writeFileSync(file, Buffer.isBuffer(data) ? data : JSON.stringify(data, null, 2));
}
function png(args, input) {
  const result = spawnSync("ffmpeg", ["-hide_banner", "-loglevel", "error", ...args,
    "-frames:v", "1", "-threads", "1", "-c:v", "png", "-f", "image2pipe", "pipe:1"], { input });
  if (result.status !== 0) throw result.error ?? new Error(result.stderr.toString());
  return result.stdout;
}

const modelTemplate = source("models/Bedrock/items/sea_tongs/sea_tongs.bbmodel");
const palette = [
  0xce5b2f, 0xd66734, 0xf1ca9f, 0xe3632a, 0x533d2c, 0xd99851,
  0xa4462c, 0x793627, 0x352826, 0xffdfae, 0xaf7958, 0xeb8b50,
];
const pixels = Buffer.alloc(64 * 64 * 4, 255);
function paint(x, y, color) {
  const index = (x + 64 * y) * 4;
  pixels[index] = color >> 16;
  pixels[index + 1] = color >> 8 & 255;
  pixels[index + 2] = color & 255;
}
for (const [index, color] of palette.entries()) {
  for (let x = 0; x < 8; x++) for (let y = 0; y < 8; y++) {
    paint(index % 8 * 8 + x, 48 + Math.floor(index / 8) * 8 + y, color);
  }
}
for (let x = 0; x < 48; x++) for (let y = 0; y < 36; y++) {
  paint(x, y, y < 24 && x > 8 && x < 39 ? palette[1] : palette[0]);
}
const spots = [
  [24, 6, 2], [13, 9, 2], [35, 9, 2], [19, 11, 1.6], [29, 11, 1.6],
  [7, 13, 1], [41, 13, 1], [15, 16, 1.6], [33, 16, 1.6], [24, 16, 1.2],
  [10, 20, 1.2], [38, 20, 1.2], [20, 21, 1.1], [28, 21, 1.1], [24, 25, 1],
  [14, 26, 1], [34, 26, 1], [19, 29, 0.8], [29, 29, 0.8],
];
for (const [cx, cy, radius] of spots) {
  const extent = Math.ceil(radius);
  for (let x = cx - extent; x <= cx + extent; x++) for (let y = cy - extent; y <= cy + extent; y++) {
    if (Math.hypot(x - cx, y - cy) <= radius) paint(x, y, cy < 23 ? palette[2] : palette[11]);
  }
}
for (let x = 48; x < 64; x++) for (let y = 0; y < 36; y++) paint(x, y, palette[3]);
for (const [x, y] of [[53, 6], [59, 9], [55, 14], [58, 18], [52, 23]]) {
  for (const [dx, dy] of [[0, 0], [1, 0], [0, 1], [-1, 0]]) paint(x + dx, y + dy, palette[2]);
}
for (let x = 0; x < 32; x++) for (let y = 36; y < 48; y++) {
  const center = Math.abs(x - 15.5);
  const segment = Math.round(center / 5);
  const seam = (y + Math.round(center / 3)) % 4 === 0 || (segment === 1 && center === 4);
  paint(x, y, seam ? 0xbf8b67 : y < 40 ? 0xd9aa83 : 0xe3b58e);
}
const atlas = png(["-f", "rawvideo", "-pixel_format", "rgba", "-video_size", "64x64", "-i", "pipe:0"], pixels);
save(texturePath, atlas);
function embed(texture, image, size, name = texture.name) {
  return { ...texture, uuid: randomUUID(), name, width: size, height: size, uv_width: size, uv_height: size,
    source: `data:image/png;base64,${image.toString("base64")}` };
}
const creature = {
  meta: modelTemplate.meta, name: "Shore Crab", model_identifier: crab.model.slice(9),
  resolution: { width: 64, height: 64 }, visible_box: [2, 2, 0.5],
  textures: [embed(modelTemplate.textures[0], atlas, 64, "shore_crab.png")], groups: [], outliner: [], elements: [], animations: [],
};
const sides = ["north", "east", "south", "west", "up", "down"];
function group(model, name, origin, parent = model.outliner) {
  const uuid = randomUUID();
  const children = [];
  parent.push({ uuid, isOpen: false, children });
  model.groups.push({ uuid, name, origin, rotation: [0, 0, 0], export: true, visibility: true });
  return { uuid, name, origin, children };
}
function swatch(index) {
  const x = index % 8 * 8;
  const y = 48 + Math.floor(index / 8) * 8;
  return [x + 2, y + 2, x + 6, y + 6];
}
function cube(node, name, from, to, ink, { origin = node.origin, rotation = [0, 0, 0], top, bottom } = {}) {
  const uuid = randomUUID();
  const maps = { up: top, down: bottom };
  creature.elements.push({ uuid, type: "cube", name, from, to, origin, rotation, box_uv: false, autouv: 0, shade: true,
    faces: Object.fromEntries(sides.map((face) => [face, { texture: 0, uv: maps[face] ?? swatch(ink) }])) });
  node.children.push(uuid);
}
function beam(node, name, a, b, width, depth, ink, top) {
  const d = b.map((coordinate, i) => coordinate - a[i]);
  const length = Math.hypot(...d);
  const yaw = -Math.atan2(d[2], Math.hypot(d[0], d[1])) * 180 / Math.PI;
  const roll = Math.atan2(d[1], d[0]) * 180 / Math.PI;
  // Align local +X to the endpoint using Blockbench's ZYX rotation order.
  cube(node, name, [a[0] - 0.10, a[1] - width / 2, a[2] - depth / 2],
    [a[0] + length + 0.06, a[1] + width / 2, a[2] + depth / 2],
    ink, { origin: a, rotation: [0, yaw, roll], top });
}
const root = group(creature, "crab_root", [0, 0, 0]);
const body = group(creature, "carapace", [0, 1.65, 0], root.children);
const shellTop = (x, z) => [24 + x * 7.5, 18 + z * 6.8];
const shellBottom = (x, z) => [16 + x * 5, 42 + z * 2.15];
// Wider middle rows and successively inset layers give the shell a rounded profile on all axes.
const shellLayers = [
  { name: "belly", y0: 0.71, y1: 1.43, depth: 0.73, width: 0.79, ink: 10, bottom: shellBottom },
  { name: "belly_shoulder", y0: 1.43, y1: 2.17, depth: 0.91, width: 0.94, ink: 10, bottom: shellBottom },
  { name: "rim", y0: 2.17, y1: 2.83, depth: 1, width: 1, ink: 6, top: shellTop },
  { name: "shoulder", y0: 2.83, y1: 3.49, depth: 0.94, width: 0.94, ink: 0, top: shellTop },
  { name: "dome", y0: 3.49, y1: 4.06, depth: 0.79, width: 0.82, ink: 0, top: shellTop },
  { name: "crown", y0: 4.06, y1: 4.55, depth: 0.59, width: 0.64, ink: 1, top: shellTop },
];
const shellRows = [
  [-2.56, -2.14, 1.53], [-2.14, -1.59, 2.29], [-1.59, -0.83, 2.78],
  [-0.83, 0.75, 3.07], [0.75, 1.54, 2.88], [1.54, 2.15, 2.43], [2.15, 2.61, 1.63],
];
for (const { name, y0, y1, depth, width, ink, top, bottom } of shellLayers) {
  for (const [i, [z0, z1, halfWidth]] of shellRows.entries()) {
    const x = halfWidth * width;
    const near = z0 * depth;
    const far = z1 * depth;
    const uv = (map) => map && [...map(-x, near), ...map(x, far)];
    cube(body, `${name}_${i}`, [-x, y0, near], [x, y1, far], ink, { top: uv(top), bottom: uv(bottom) });
  }
}
const legs = [];
const pincers = [];
for (const sign of [-1, 1]) {
  const side = sign < 0 ? "left" : "right";
  const at = (x, y, z) => [x * sign, y, z];
  const box = (node, name, x0, x1, y0, y1, z0, z1, ink, options) => cube(node, name,
    [Math.min(x0 * sign, x1 * sign), y0, z0], [Math.max(x0 * sign, x1 * sign), y1, z1], ink, options);
  box(body, `${side}_eye_stem`, 0.82, 1.49, 2.08, 3.08, -2.78, -2.11, 10);
  box(body, `${side}_eye`, 0.71, 1.52, 2.79, 3.36, -3.02, -2.35, 8, { top: swatch(4) });
  for (const [i, [hipX, hipZ, kneeX, kneeZ, toeX, toeZ]] of [
    [2.28, -1.19, 3.75, -1.4, 4.65, -1.37],
    [2.54, -0.42, 4.06, -0.40, 4.92, 0.09],
    [2.50, 0.52, 3.89, 0.93, 4.52, 1.86],
    [2.12, 1.24, 3.12, 2.09, 3.24, 3.10],
  ].entries()) {
    const hip = at(hipX, 1.51, hipZ);
    const knee = at(kneeX, 1.25, kneeZ);
    const toe = at(toeX, 0.16, toeZ);
    const leg = group(creature, `${side}_leg_${i + 1}`, hip, root.children);
    legs.push({ ...leg, sign, i });
    beam(leg, "upper_leg", hip, knee, 0.57, 0.65, 0);
    const foot = toe.map((point, axis) => point * 0.78 + knee[axis] * 0.22);
    beam(leg, "tapered_foot", knee, foot, 0.35, 0.37, 5);
    beam(leg, "toe_tip", foot, toe, 0.23, 0.26, 4);
  }
  const pivot = at(2.06, 1.63, -1.53);
  const wrist = at(3.21, 2.25, -2.45);
  const claw = group(creature, `${side}_claw`, pivot, root.children);
  beam(claw, "claw_arm", pivot, wrist, 0.84, 0.84, 6);
  box(claw, "claw_palm", 2.29, 3.89, 1.91, 3.15, -3.52, -2.33, 3, { top: [49, 3, 63, 24] });
  beam(claw, "fixed_finger", at(3.40, 2.6, -3.13), at(3.43, 2.68, -4.18), 0.78, 0.69, 3);
  beam(claw, "fixed_tip", at(3.43, 2.68, -4.16), at(2.90, 2.66, -4.46), 0.48, 0.45, 4);
  const jaw = group(creature, `${side}_pincer`, at(2.53, 2.43, -3.1), claw.children);
  beam(jaw, "moving_finger", jaw.origin, at(2.25, 2.51, -3.82), 0.52, 0.49, 0);
  beam(jaw, "moving_tip", at(2.25, 2.51, -3.80), at(2.70, 2.60, -4.04), 0.31, 0.32, 4);
  pincers.push({ claw, jaw, sign });
}

function animation(model, name, length, loop = "once") {
  const clip = { uuid: randomUUID(), name, length, loop, snapping: 100, override: false, animators: {} };
  model.animations.push(clip);
  return clip;
}
function track(clip, node, channel, keys) {
  const animator = clip.animators[node.uuid] ??= { name: node.name, type: "bone", keyframes: [] };
  for (const [time, xyz] of keys) {
    const [x, y, z] = xyz.map((value) => String(Math.round(value * 10000) / 10000));
    animator.keyframes.push({ uuid: randomUUID(), time, channel, interpolation: "linear", color: -1, data_points: [{ x, y, z }] });
  }
}
const idle = animation(creature, "animation.xbgd.shore_crab.idle", 1.2, "loop");
const walk = animation(creature, "animation.xbgd.shore_crab.scuttle", 0.64, "loop");
const held = animation(creature, "animation.xbgd.shore_crab.held", 0.8, "loop");
for (const { claw, jaw, sign } of pincers) {
  track(idle, jaw, "rotation", [[0, [0, 0, 0]], [0.6, [0, 9 * sign, 0]], [1.2, [0, 0, 0]]]);
  track(walk, claw, "rotation", [[0, [0, 0, 0]], [0.32, [-8, 0, 0]], [0.64, [0, 0, 0]]]);
  track(held, claw, "rotation", [[0, [0, 0, 0]], [0.4, [6, 4 * sign, 0]], [0.8, [0, 0, 0]]]);
}
for (const { uuid, name, sign, i } of legs) {
  const angle = sign * (i % 2 ? -14 : 14);
  track(walk, { uuid, name }, "rotation", [[0, [0, angle, 0]], [0.16, [0, 0, 7 * sign]], [0.32, [0, -angle, 0]],
    [0.48, [0, 0, -7 * sign]], [0.64, [0, angle, 0]]]);
  track(held, { uuid, name }, "rotation", [[0, [0, 0, 5 * sign]], [0.4, [2, 4 * sign, 11 * sign]], [0.8, [0, 0, 5 * sign]]]);
}
save(`${assets}/shore_crab.bbmodel`, creature);

function attachCrab(model, parent, point, uvOffset, rotation, pivot = [0, 1.85, 0]) {
  const copy = structuredClone(creature);
  const ids = new Map([...copy.groups, ...copy.elements].map(({ uuid }) => [uuid, randomUUID()]));
  const move = (position) => position.map((value, i) => value + point[i] - pivot[i]);
  for (const bone of copy.groups) {
    bone.uuid = ids.get(bone.uuid);
    bone.origin = move(bone.origin);
    if (bone.name === "crab_root") {
      bone.origin = point;
      bone.rotation = rotation;
    }
  }
  for (const element of copy.elements) {
    element.uuid = ids.get(element.uuid);
    for (const key of ["from", "to", "origin"]) element[key] = move(element[key]);
    for (const face of Object.values(element.faces)) {
      face.uv = face.uv.map((value, i) => value + uvOffset[i % 2]);
    }
  }
  function remap(child) {
    return typeof child === "string" ? ids.get(child) :
      { ...child, uuid: ids.get(child.uuid), children: child.children.map(remap) };
  }
  parent.push(...copy.outliner.map(remap));
  model.elements.push(...copy.elements);
  model.groups.push(...copy.groups);
  return { node: copy.groups[0], ids };
}
function findNode(nodes, id) {
  for (const node of nodes) {
    if (typeof node === "string") continue;
    if (node.uuid === id) return node;
    const nested = findNode(node.children, id);
    if (nested) return nested;
  }
}
const item = { ...creature, name: "Shore Crab Specimen", model_identifier: crab.heldModel.slice(9),
  groups: [], outliner: [], elements: [], animations: [] };
const itemRig = attachCrab(item, item.outliner, [0, 0, 0], [0, 0], [0, 0, 0]);
const itemIdle = animation(item, "animation.xbgd.shore_crab_specimen.held", held.length, "loop");
itemIdle.animators = Object.fromEntries(Object.entries(held.animators).map(([id, animator]) => [itemRig.ids.get(id), animator]));
save(`${assets}/shore_crab_specimen.bbmodel`, item);

function previewAtlas(texture, x, y) {
  const original = Buffer.from(texture.source.split(",")[1], "base64");
  return png(["-f", "image2pipe", "-i", "pipe:0", "-i", join(output, texturePath),
    "-filter_complex", `[0:v]format=rgba,pad=128:128:0:0:color=black@0[base];[base][1:v]overlay=${x}:${y}:format=rgb,format=rgba`], original);
}
const unit = [1, 1, 1];
const hidden = [0, 0, 0];
const legCycle = [[0, 0], [0.2, 25], [0.4, 0], [0.6, -25], [0.8, 0]];
function addInspect(model, skin, view, linked) {
  const first = view === "first";
  const bone = (name) => model.groups.find((entry) => entry.name === name);
  const arm = first ? [70, 0, 9] : [86, 0, -21];
  const start = first ? [21, 0, -6] : [0, 0, 0];
  const free = first ? [0, 0, 0] : [-12, 0, 8];
  const propOffset = first ? [0, -6.8, -3.7] : [0, -6.4, -0.7];
  const propTilt = first ? [-14, -10, 12] : [-19, 0, 8];
  let rig;
  if (linked) {
    model.textures = [embed(model.textures[0], previewAtlas(model.textures[0], 64, 0), 128)];
    model.resolution = { width: 128, height: 128 };
    const socket = bone("leftItem");
    rig = attachCrab(model, findNode(model.outliner, socket.uuid).children, socket.origin, [64, 0], [0, 0, 0]);
  }
  const prefix = `animation.xbgd.shore_crab.${skin}.${view}`;
  const draw = animation(model, `${prefix}.inspect_draw`, inspectMotion.draw, "hold");
  const show = animation(model, `${prefix}.inspect_hold`, 0.8, "loop");
  const stow = animation(model, `${prefix}.inspect_stow`, inspectMotion.stow);
  track(draw, bone("leftArm"), "rotation", [[0, start], [0.12, [22, -9, 5]], [0.32, [arm[0] + 8, 0, arm[2] - 3]], [inspectMotion.draw, arm]]);
  track(show, bone("leftArm"), "rotation", [[0, arm], [0.8, arm]]);
  // Bake easing at the clip's snapping rate so Bedrock and Blockbench use the same curve.
  const stowSamples = Array.from({ length: Math.round(stow.length * stow.snapping) + 1 },
    (_, frame) => frame / stow.snapping);
  function returningPose(from, to, delay = 0) {
    return stowSamples.map((time) => {
      const eased = easeInspect((time - delay) / (stow.length - delay));
      return [time, from.map((value, i) => value + (to[i] - value) * eased)];
    });
  }
  track(stow, bone("leftArm"), "rotation", returningPose(arm, start));
  for (const [clip, keys] of [
    [draw, [[0, hidden], [inspectMotion.draw, free]]],
    [show, [[0, free], [0.8, free]]],
    [stow, [[0, free], [inspectMotion.stow, hidden]]],
  ]) {
    if (!first) {
      const armKeys = clip === stow ? returningPose(free, hidden, 0.03) : keys;
      track(clip, bone("rightArm"), "rotation", armKeys);
      track(clip, bone("head"), "rotation", armKeys.map(([time, value]) => [time, [0, value[0] * 1.5, 0]]));
    }
    track(clip, bone("leftItem"), "rotation", [[0, propTilt], [clip.length, propTilt]]);
    track(clip, bone("leftItem"), "position", [[0, propOffset], [clip.length, propOffset]]);
  }
  if (!first) {
    const step = animation(model, `${prefix}.inspect_walk`, 0.8, "loop");
    for (const [name, sign] of [["leftLeg", -1], ["rightLeg", 1]]) {
      track(step, bone(name), "rotation", legCycle.map(([time, angle]) => [time, [angle * sign, 0, 0]]));
    }
  }
  if (linked) {
    track(draw, rig.node, "scale", [[0, hidden], [inspectMotion.visibleAt - 0.08, hidden], [inspectMotion.visibleAt, unit]]);
    track(show, rig.node, "scale", [[0, unit], [0.8, unit]]);
    track(stow, rig.node, "scale", stowSamples.map((time) => [time, unit.map(() => inspectStowScale(time))]));
    for (const [id, animator] of Object.entries(held.animators)) show.animators[rig.ids.get(id)] = structuredClone(animator);
    if (!first) {
      const step = model.animations.find(({ name }) => name === `${prefix}.inspect_walk`);
      const walkPreview = animation(model, `${prefix}.inspect_walk_preview`, step.length, "loop");
      walkPreview.animators = structuredClone({ ...show.animators, ...step.animators });
    }
  }
}
for (const skin of ["steve", "alex"]) {
  const player = source(`models/Bedrock/player/shore_player_${skin}.bbmodel`);
  player.animations = [];
  for (const view of ["third", "first"]) {
    const linked = structuredClone(player);
    linked.animations = [];
    if (view === "first") {
      const arms = new Set(linked.elements.filter(({ name }) => /Arm|Sleeve/.test(name)).map(({ uuid }) => uuid));
      linked.elements = linked.elements.filter(({ uuid }) => arms.has(uuid));
      const trim = (nodes) => nodes.filter((node) => typeof node !== "string" || arms.has(node))
        .map((node) => typeof node === "string" ? node : { ...node, children: trim(node.children) });
      linked.outliner = trim(linked.outliner);
      const rightArm = linked.groups.find(({ name }) => name === "rightArm");
      const children = findNode(linked.outliner, rightArm.uuid).children;
      const rightSleeve = linked.groups.find(({ name }) => name === "rightSleeve");
      const hideRight = new Set([...children.filter((child) => typeof child === "string"),
        ...findNode(linked.outliner, rightSleeve.uuid).children]);
      linked.elements = linked.elements.filter(({ uuid }) => !hideRight.has(uuid));
      for (const node of [findNode(linked.outliner, rightArm.uuid), findNode(linked.outliner, rightSleeve.uuid)]) {
        node.children = node.children.filter((child) => !hideRight.has(child));
      }
    }
    addInspect(player, skin, view, false);
    addInspect(linked, skin, view, true);
    save(`preview/shore_crab_${skin}_${view}.bbmodel`, linked);

    const caught = source(`preview/shore_player_tongs_${skin}_${view}.bbmodel`);
    const placeholder = caught.groups.find(({ name }) => name === "preview_caught_shell");
    const anchor = findNode(caught.outliner, placeholder.uuid);
    const old = new Set(anchor.children);
    anchor.children = [];
    caught.elements = caught.elements.filter(({ uuid }) => !old.has(uuid));
    const catchClip = caught.animations.find(({ name }) => name.endsWith(".catch_success"));
    for (const key of catchClip.animators[placeholder.uuid].keyframes) key.interpolation = "step";
    const obtain = caught.animations.find(({ name }) => name.endsWith(".catch_obtain"));
    const animator = obtain.animators[placeholder.uuid];
    animator.keyframes = animator.keyframes.filter(({ channel }) => channel !== "scale");
    const firstFrame = Math.round(motion.shrinkStart * obtain.snapping);
    const lastFrame = Math.round(motion.shrinkEnd * obtain.snapping);
    const shrinkTimes = Array.from({ length: lastFrame - firstFrame + 1 },
      (_, frame) => (firstFrame + frame) / obtain.snapping);
    track(obtain, placeholder, "scale", [0, ...shrinkTimes, obtain.length].map((time) => {
      const scale = catchObtainScale(time);
      return [time, [scale, scale, scale]];
    }));
    caught.textures = [embed(caught.textures[0], previewAtlas(caught.textures[0], 64, 64), 128)];
    attachCrab(caught, anchor.children, placeholder.origin, [64, 64], [64, 0, 0], [0, 0.9, 1.49]);
    save(`preview/shore_crab_tongs_${skin}_${view}.bbmodel`, caught);
  }
  save(`models/Bedrock/player/shore_crab_inspect_${skin}.bbmodel`, player);
}
console.log(`Shore crab models generated in ${output}`);
