import { spawnSync } from "node:child_process";
import { randomUUID } from "node:crypto";
import { mkdirSync, readFileSync, writeFileSync } from "node:fs";
import { createRequire } from "node:module";
import { join, resolve } from "node:path";
import { motion } from "../models/Bedrock/items/sea_tongs/sea_tongs_control.mjs";

const [sourceDir, outputDir = ".", projectDir = "."] = process.argv.slice(2);
if (!sourceDir) throw new Error("Pass the Mojang sample directory as the first argument.");
const renderHome = process.env.BB_RENDER_HOME ?? join(process.env.LOCALAPPDATA, "blockbench-mcp-headless", "render");
const { Euler, Quaternion, Vector3, MathUtils } = createRequire(join(renderHome, "package.json"))("three");
const toolPath = "models/Bedrock/items/sea_tongs/sea_tongs.bbmodel";
const tool = JSON.parse(readFileSync(join(projectDir, toolPath), "utf8"));
const stock = JSON.parse(readFileSync(join(sourceDir, "humanoid.custom.geo.json"), "utf8"))["minecraft:geometry"][0];
const playerDir = join(outputDir, "models", "Bedrock", "player");
const previewDir = join(outputDir, "preview");
for (const dir of [playerDir, previewDir]) mkdirSync(dir, { recursive: true });

const v = (x, y, z) => new Vector3(x, y, z);
const vec = (values) => new Vector3(...values);
const flipX = ([x, y, z]) => [-x || 0, y, z];
const rotate = (x, y = 0, z = 0) => new Quaternion().setFromEuler(new Euler(
  MathUtils.degToRad(x), MathUtils.degToRad(y), MathUtils.degToRad(z), "ZYX",
));
const degrees = (q) => new Euler().setFromQuaternion(q, "ZYX").toArray().slice(0, 3).map(MathUtils.radToDeg);
const round = (n) => Number(n.toFixed(5));
const snapping = 100;
const names = ["rightArm", "leftArm"];
const signs = [1, -1];
const slot = vec(flipX(stock.bones.find(({ name }) => name === "rightItem").pivot));
const bite = [0, 10.55, 0];
const gripLocator = tool.elements.find(({ name }) => name === "catch_grip");
if (!gripLocator) {
  const uuid = randomUUID();
  tool.elements.push({ uuid, name: "catch_grip", type: "locator", position: bite, rotation: [0, 0, 0], export: true });
  tool.outliner[0].children.push(uuid);
}

// Pose keys hold torso tilt, head tilt, leg swing, and the weight of the support hand.
// Pose columns finish with [third-person pitch, first-person pitch, tool roll, aim height].
const held = [0, 0, 0, 0, 1, -27, -68, 25, 22];
const aim = [-13, -8, 0, 0, 1, -115, -104, 0, 15.4];
const reach = [-37, 6, 21, -25, 1, -119, -113, -2, 13.5];
const lift = [-35, 6, 24, -24, 1, -121, -110, -1, 13.8];
const display = [6, 24, 0, 0, 1, -10, -88, -20, 26.8];
const step = (right, left) => [aim[0], aim[1], right, left, ...aim.slice(4)];
const poses = {
  held_idle: [[0, held], [0.8, held]],
  ready: [[0, held], [0.08, [-6, -4, 0, 0, 1, -78, -86, 12, 18]], [motion.ready, aim]],
  aim_idle: [[0, aim], [0.8, aim]],
  sneak: [[0, aim], [0.23, step(-13, 13)], [0.46, aim], [0.69, step(13, -13)], [0.92, aim]],
  catch_release: [
    [0, aim],
    [0.07, [-8, -5, -16, 3, 1, -92, -96, 4, 17]],
    [motion.close, reach],
    [motion.liftStart, lift],
    [0.53, [-20, -1, 12, -14, 1, -110, -103, 8, 15.6]],
    [0.67, [-8, -3, 2, -4, 1, -73, -84, 16, 18.4]],
    [motion.recover, held],
  ],
  catch_obtain: [
    [0, lift],
    [0.10, [-12, 10, 10, -10, 1, -76, -92, -4, 20]],
    [0.27, display],
    [0.73, [5, 22, 0, 0, 1, -13, -89, -21, 26.4]],
    [0.86, [-2, 8, 0, 0, 0.82, -33, -89, 2, 23.8]],
    [motion.stow, [-11, -7, 0, 0, 0, -49, -83, 24, 20]],
    [1.24, [-11, -6, 0, 0, 0.25, -43, -79, 26, 20.8]],
    [motion.obtain, held],
  ],
};
poses.catch_success = poses.catch_release.filter(([time]) => time <= motion.liftStart);
const hitMotion = [
  [0.10, [17, -25, 21, -28, 0.35, -42, -58, -15, 21]],
  [0.28, [7, -13, -14, 21, 0, -55, -63, -10, 19]],
  [0.43, [-11, 20, 23, -22, 0, -85, -88, -8, 15.5]],
  [0.70, [-5, 7, -10, 12, 0.65, -49, -60, 10, 19]],
  [motion.hit, held],
];
poses.hit_recover = [[0, aim], ...hitMotion];
poses.hit_held = [[0, held], ...hitMotion];

const opened = 13;
const toolClips = {
  ready: ["hold", [[0, 0], [0.08, 3], [0.14, 11], [motion.ready, opened]]],
  aim_idle: ["loop", [[0, opened], [0.8, opened]]],
  catch_release: ["once", [[0, opened], [0.12, opened], [motion.close, 0], [motion.recover, 0]]],
  catch_obtain: ["once", [[0, 0], [0.84, 0], [0.99, 4], [motion.stow, 0], [motion.obtain, 0]]],
  hit_recover: ["once", [[0, opened], [0.1, 0], [0.24, 5], [0.42, 0], [motion.hit, 0]]],
};
const toolKey = (name) => ({ sneak: "aim_idle", catch_success: "catch_release" })[name] ?? name;
const jawKeys = (name) => toolClips[toolKey(name)]?.[1] ?? [[0, 0], [poses[name].at(-1)[0], 0]];

tool.animations = Object.entries(toolClips).map(([name, [loop, keys]]) => ({
  uuid: randomUUID(), name: `animation.sea_tongs.${name}`, loop, length: keys.at(-1)[0], snapping, override: false,
  animators: Object.fromEntries(tool.groups.filter((bone) => bone.name.endsWith("_jaw")).map((bone) => [
    bone.uuid, {
      name: bone.name, type: "bone",
      keyframes: keys.map(([time, opening]) => ({
        uuid: randomUUID(), time, channel: "rotation", color: -1, interpolation: "linear",
        data_points: [{ x: "0", y: "0", z: String((bone.name === "left_jaw" ? 1 : -1) * opening) }],
      })),
    },
  ])),
}));
const toolAnimations = new Map(tool.animations.map((clip) => [clip.name.split(".").at(-1), clip]));
function sample(keys, time) {
  const after = keys.findIndex(([t]) => t > time);
  if (after < 0) return keys.at(-1)[1];
  const [from, a] = keys[after - 1];
  const [to, b] = keys[after];
  const weight = (time - from) / (to - from);
  return Array.isArray(a) ? a.map((value, i) => MathUtils.lerp(value, b[i], weight)) : MathUtils.lerp(a, b, weight);
}

function textureSource(skinName, linked) {
  const skin = join(sourceDir, `${skinName}.png`);
  if (!linked) return readFileSync(skin);
  const combined = spawnSync("ffmpeg", [
    "-hide_banner", "-loglevel", "error", "-i", skin,
    "-i", join(projectDir, "textures", "items", "sea_tongs_texture.png"),
    "-filter_complex", [
      "[0:v]format=rgba[a];[1:v]format=rgba[b];[a][b]hstack,pad=128:128:0:0:color=black@0",
      "drawbox=x=0:y=68:w=8:h=8:color=0xBA9579:t=fill:replace=1",
      "drawbox=x=8:y=68:w=8:h=8:color=0xDFC1A0:t=fill:replace=1",
      "drawbox=x=16:y=68:w=8:h=8:color=0xB35442:t=fill:replace=1",
    ].join(","),
    "-frames:v", "1", "-f", "image2pipe", "-c:v", "png", "pipe:1",
  ]);
  if (combined.status !== 0) throw new Error(combined.stderr.toString());
  return combined.stdout;
}

function makeProject(skinName, view, linked) {
  const atlas = textureSource(skinName, linked);
  const format = { ...tool.meta, box_uv: false };
  const model = {
    meta: format, name: `vanilla_${skinName}_${view}`, model_identifier: `vanilla_${skinName}_${view}`,
    resolution: { width: linked ? 128 : 64, height: linked ? 128 : 64 },
    visible_box: [4, 4, 1], groups: [], elements: [], outliner: [], animations: [],
    textures: [{
      ...tool.textures[0], uuid: randomUUID(), name: `${skinName}_preview.png`,
      width: linked ? 128 : 64, height: linked ? 128 : 64,
      uv_width: linked ? 128 : 64, uv_height: linked ? 128 : 64,
      source: "data:" + "image/png;base64," + atlas.toString("base64"),
    }],
  };
  const nodes = new Map();
  const bones = new Map();
  for (const bone of stock.bones) {
    const uuid = randomUUID();
    const origin = flipX(bone.pivot);
    const node = { uuid, isOpen: false, children: [] };
    nodes.set(bone.name, node);
    bones.set(bone.name, { uuid, origin });
    model.groups.push({ uuid, name: bone.name, origin, rotation: [0, 0, 0], export: true, visibility: true });
    if (view === "first" && !/Arm|Sleeve/.test(bone.name)) continue;
    for (const [index, cube] of (bone.cubes ?? []).entries()) {
      const width = skinName === "alex" && /Arm|Sleeve/.test(bone.name) ? 3 : cube.size[0];
      const [x, y, z] = cube.origin;
      const lowerX = x < -4 ? 4 : -4 - width;
      const from = [width !== cube.size[0] ? lowerX : -x - cube.size[0], y, z];
      const to = [from[0] + width, y + cube.size[1], z + cube.size[2]];
      const elementId = randomUUID();
      model.elements.push({
        uuid: elementId, name: `${bone.name}_cube_${index}`, type: "cube", from, to, origin,
        rotation: [0, 0, 0], box_uv: true, uv_offset: cube.uv, inflate: cube.inflate ?? 0,
        autouv: 0, shade: true,
        faces: Object.fromEntries(["north", "east", "south", "west", "up", "down"].map((face) => [face, { uv: [0, 0, 1, 1], texture: 0 }])),
      });
      node.children.push(elementId);
    }
  }
  for (const bone of stock.bones) {
    (bone.parent ? nodes.get(bone.parent).children : model.outliner).push(nodes.get(bone.name));
  }
  if (linked) {
    const move = (xyz) => xyz.map((axis, i) => round(axis + slot.getComponent(i)));
    model.groups.push(...tool.groups.map((group) => ({ ...group, origin: move(group.origin) })));
    model.elements.push(...tool.elements.filter(({ type }) => type === "cube").map((element) => ({
      ...element, from: move(element.from), to: move(element.to), origin: move(element.origin),
      faces: Object.fromEntries(Object.entries(element.faces).map(([face, data]) => [
        face, { ...data, uv: data.uv.map((n, i) => i % 2 === 0 ? n + 64 : n) },
      ])),
    })));
    const toolOutline = structuredClone(tool.outliner);
    const locatorId = tool.elements.find(({ name }) => name === "catch_grip").uuid;
    toolOutline[0].children = toolOutline[0].children.filter((id) => id !== locatorId);
    nodes.get("rightItem").children.push(...toolOutline);

    const name = "preview_caught_shell";
    const uuid = randomUUID();
    const origin = move(bite);
    const prop = { uuid, isOpen: false, children: [] };
    model.groups.push({ uuid, name, origin, rotation: [0, 0, 0], export: true, visibility: true });
    bones.set(name, { uuid, origin });
    toolOutline[0].children.push(prop);
    const parts = [
      [[-1.5, 0, -0.88], [1.5, 1.65, 0.88], 0],
      [[-1.12, 1.63, -0.76], [1.12, 2.08, 0.76], 1],
      [[-1.12, 0.18, -1.16], [1.12, 1.48, 1.16], 1],
      [[-0.76, 1.96, -0.36], [-0.28, 2.72, 0.3], 2],
      [[0.17, 1.96, -0.22], [0.67, 2.6, 0.43], 2],
    ];
    for (const [from, to, swatch] of parts) {
      const uuid = randomUUID();
      const x = swatch * 8 + 2;
      const face = { uv: [x, 70, x + 4, 74], texture: 0 };
      model.elements.push({
        uuid, name, type: "cube", origin, from: from.map((value, i) => value + origin[i]),
        to: to.map((value, i) => value + origin[i]), rotation: [0, 0, 0], box_uv: false,
        shade: true, export: true,
        faces: Object.fromEntries(["north", "east", "south", "west", "up", "down"].map((side) => [side, face])),
      });
      prop.children.push(uuid);
    }
  }
  return { model, bones };
}

function twoHandPosition(shoulders, offsets, length, wish) {
  const centers = shoulders.map((shoulder, i) => shoulder.clone().sub(offsets[i]));
  const midpoint = centers[0].clone().lerp(centers[1], 0.5);
  const axis = centers[1].clone().sub(centers[0]);
  const halfDistance = axis.length() / 2;
  if (halfDistance >= length) throw new Error("The handle spacing is outside rigid arm reach.");
  axis.normalize();
  const direction = wish.clone().sub(midpoint);
  direction.addScaledVector(axis, -direction.dot(axis)).normalize();
  return midpoint.addScaledVector(direction, Math.sqrt(length ** 2 - halfDistance ** 2));
}

function animate(asset, skinName, view, name, linked) {
  const first = view === "first";
  const walking = name === "sneak";
  if (walking && first && !linked) return;
  const keys = poses[name];
  const length = keys.at(-1)[0];
  const loop = name === "held_idle" || walking ? "loop" : toolClips[name]?.[0] ?? "once";
  const jaw = jawKeys(name);
  const animators = {};
  function set(bone, channel, values, time) {
    const { uuid } = asset.bones.get(bone);
    const track = animators[uuid] ??= { name: bone, type: "bone", keyframes: [] };
    const prev = track.keyframes.findLast((key) => key.channel === channel)?.data_points[0];
    const [x, y, z] = values.map((n, i) => {
      const last = Number(prev?.["xyz"[i]]);
      return String(round(channel === "rotation" && prev ? last + MathUtils.euclideanModulo(n - last + 180, 360) - 180 : n));
    });
    track.keyframes.push({ uuid: randomUUID(), time, channel, color: -1, interpolation: "linear", data_points: [{ x, y, z }] });
  }
  const times = [...new Set([
    ...keys.map(([t]) => t), ...jaw.map(([t]) => t).filter((t) => t <= length),
    ...Array.from({ length: Math.ceil(round(length * snapping) / 2) }, (_, i) => i * 2 / snapping),
    length,
  ])].sort((a, b) => a - b);
  for (const time of times) {
    const [lean, head, rightLeg, leftLeg, support, pitch, viewPitch, roll, handHeight] = sample(keys, time);
    const waist = first ? rotate(0) : rotate(lean);
    const waistPivot = v(0, 12, 0);
    const shoulders = names.map((arm) => vec(asset.bones.get(arm).origin).sub(waistPivot).applyQuaternion(waist).add(waistPivot));
    const opening = sample(jaw, time);
    const toolRotation = rotate(first ? viewPitch : pitch, 0, roll);
    const offsets = signs.map((sign) => {
      const hinge = v(0, 3.1, 0);
      return v(sign * (skinName === "alex" ? 2.72 : 3.15), -2.55, -sign * 0.31)
        .sub(hinge).applyQuaternion(rotate(0, 0, sign * opening)).add(hinge).applyQuaternion(toolRotation);
    });
    const handBasis = (sign) => v(sign * (skinName === "alex" ? 0.5 : 1), -9.1, -0.12);
    const armLength = handBasis(1).length();
    const viewHeight = first ? handHeight + 1.5 - Math.max(0, handHeight - 22) * 0.8 : handHeight;
    const target = twoHandPosition(shoulders, offsets, armLength, v(0, viewHeight, -11));
    const aims = names.map((_, i) => new Quaternion().setFromUnitVectors(
      handBasis(signs[i]).normalize(), target.clone().add(offsets[i]).sub(shoulders[i]).normalize(),
    ));
    const obtaining = name === "catch_obtain";
    const right = rotate(first ? 47 : 43, 0, 5).slerp(aims[0], obtaining ? 1 : support);
    const position = handBasis(1).applyQuaternion(right).add(shoulders[0]).sub(offsets[0]);
    const freeLeft = obtaining
      ? new Quaternion().setFromUnitVectors(handBasis(-1).normalize(), position.clone()
        .add(vec(bite).applyQuaternion(toolRotation)).sub(shoulders[1]).normalize())
        .slerp(rotate(first ? -48 : -20, 0, 13), MathUtils.smoothstep(time, motion.stow - 0.06, 1.24))
      : rotate(first ? -7 : -2, 0, -6);
    const left = freeLeft.slerp(aims[1], support);
    if (support === 1) {
      const leftHand = handBasis(-1).applyQuaternion(left).add(shoulders[1]);
      if (leftHand.distanceTo(position.clone().add(offsets[1])) > 1e-5) throw new Error("Support hand lost its contact point.");
    }
    const rightInverse = right.clone().invert();
    const rightPivot = vec(asset.bones.get("rightArm").origin);
    const itemOffset = position.clone().sub(shoulders[0]).applyQuaternion(rightInverse).sub(slot.clone().sub(rightPivot));
    if (!walking || linked) {
      set("rightArm", "rotation", degrees(waist.clone().invert().multiply(right)), time);
      set("leftArm", "rotation", degrees(waist.clone().invert().multiply(left)), time);
      set("rightItem", "rotation", degrees(rightInverse.multiply(toolRotation)), time);
      set("rightItem", "position", itemOffset.toArray(), time);
    }
    if (!first && (!walking || linked)) {
      set("waist", "rotation", [lean, 0, 0], time);
      set("head", "rotation", [head, 0, 0], time);
    }
    if (!first && (walking || ["catch_release", "catch_success", "catch_obtain", "hit_recover", "hit_held"].includes(name))) {
      set("rightLeg", "rotation", [rightLeg, 0, 0], time);
      set("leftLeg", "rotation", [leftLeg, 0, 0], time);
      const minFoot = Math.min(...[rightLeg, leftLeg].map((angle) => {
        const radians = MathUtils.degToRad(angle);
        return 12 - 12.25 * Math.cos(radians) - 2.25 * Math.abs(Math.sin(radians));
      }));
      if (walking) {
        const lift = Math.max(0, -minFoot - 0.25);
        set("rightLeg", "position", [0, lift, 0], time);
        set("leftLeg", "position", [0, lift, 0], time);
      } else {
        set("root", "position", [0, -minFoot - 0.25, 0], time);
      }
    }
  }
  if (linked) {
    const clip = toolAnimations.get(toolKey(name));
    const jawAnimators = structuredClone(clip?.animators ?? {});
    if (walking) {
      for (const animator of Object.values(jawAnimators)) animator.keyframes.at(-1).time = length;
    }
    if (name === "catch_success") {
      for (const animator of Object.values(jawAnimators)) animator.keyframes.at(-1).time = length;
    }
    Object.assign(animators, jawAnimators);
    const scale = name === "catch_success" ? [[0, 0], [motion.close - 0.01, 0], [motion.close, 1], [length, 1]]
      : name === "catch_obtain" ? [[0, 1], [motion.stow - 0.01, 1], [motion.stow, 0], [length, 0]]
      : [[0, 0], [length, 0]];
    for (const [time, value] of scale) set("preview_caught_shell", "scale", [value, value, value], time);
  }
  asset.model.animations.push({
    uuid: randomUUID(), name: `animation.xbgd.sea_tongs.${skinName}.${view}.${name}`,
    length, loop, snapping, override: false, animators,
  });
}

mkdirSync(join(outputDir, "models", "Bedrock", "items", "sea_tongs"), { recursive: true });
writeFileSync(join(outputDir, toolPath), JSON.stringify(tool, null, 2));
for (const skinName of ["steve", "alex"]) {
  const animationProject = makeProject(skinName, "third", false);
  for (const view of ["third", "first"]) {
    const linked = makeProject(skinName, view, true);
    for (const name of Object.keys(poses)) {
      if (name !== "catch_success") animate(animationProject, skinName, view, name, false);
      animate(linked, skinName, view, name, true);
    }
    writeFileSync(join(previewDir, `shore_player_tongs_${skinName}_${view}.bbmodel`), JSON.stringify(linked.model, null, 2));
  }
  writeFileSync(join(playerDir, `shore_player_${skinName}.bbmodel`), JSON.stringify(animationProject.model, null, 2));
}
console.log(`Vanilla animation sources written to ${resolve(outputDir)}`);
