import { deflateSync } from "node:zlib";
import { randomUUID } from "node:crypto";
import { mkdirSync, writeFileSync } from "node:fs";
import { createRequire } from "node:module";
import { join } from "node:path";

const out = process.argv[2] ?? process.cwd();
const renderHome = process.env.BB_RENDER_HOME ?? join(process.env.LOCALAPPDATA, "blockbench-mcp-headless", "render");
const { Euler, Matrix4, Quaternion, Vector3, MathUtils } = createRequire(join(renderHome, "package.json"))("three");

function crc32(buffer) {
  let crc = 0xffffffff;
  for (const byte of buffer) {
    crc ^= byte;
    for (let bit = 0; bit < 8; bit++) {
      crc = (crc >>> 1) ^ (crc & 1 ? 0xedb88320 : 0);
    }
  }
  return (crc ^ 0xffffffff) >>> 0;
}

function chunk(type, data) {
  const name = Buffer.from(type);
  const body = Buffer.concat([name, data]);
  const result = Buffer.alloc(body.length + 8);
  result.writeUInt32BE(data.length, 0);
  body.copy(result, 4);
  result.writeUInt32BE(crc32(body), body.length + 4);
  return result;
}

function encodePng(pixels, width, height) {
  const rows = Buffer.alloc(height * (width * 4 + 1));
  for (let y = 0; y < height; y++) {
    const rowStart = y * (width * 4 + 1);
    rows[rowStart] = 0;
    for (let x = 0; x < width; x++) {
      const color = pixels[y][x];
      const i = rowStart + 1 + x * 4;
      rows[i] = color[0];
      rows[i + 1] = color[1];
      rows[i + 2] = color[2];
      rows[i + 3] = color[3];
    }
  }
  const header = Buffer.alloc(13);
  header.writeUInt32BE(width, 0);
  header.writeUInt32BE(height, 4);
  header[8] = 8;
  header[9] = 6;
  return Buffer.concat([
    Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]),
    chunk("IHDR", header),
    chunk("IDAT", deflateSync(rows)),
    chunk("IEND", Buffer.alloc(0)),
  ]);
}

const atlasSize = 64;
const toolDir = join(out, "models", "Bedrock", "items", "sea_tongs");
const playerDir = join(out, "models", "Bedrock", "player");
const textureDir = join(out, "textures", "items");
const previewDir = join(out, "preview");
for (const dir of [toolDir, playerDir, textureDir, previewDir]) mkdirSync(dir, { recursive: true });

const rgba = (hex) => [...Buffer.from(hex, "hex"), 255];
const pixels = Array.from({ length: atlasSize }, () =>
  Array.from({ length: atlasSize }, () => [0, 0, 0, 0]),
);
function paint(x, y, width, height, pattern) {
  for (let row = 0; row < height; row++) {
    for (let col = 0; col < width; col++) {
      pixels[y + row][x + col] = rgba(pattern(col, row));
    }
  }
  return [x, y, x + width, y + height];
}

// These tool swatches are sampled from the BWIKI item image.
const gold = paint(2, 2, 4, 15, (u, v) => {
  if (u === 2 && [2, 5, 8].includes(v)) return "5a3918";
  if (u === 0) return "fff7ce";
  if (u === 3) return "fcd277";
  return v < 10 ? "ffe79e" : "ffd781";
});
const goldOther = paint(8, 2, 4, 15, (u, v) =>
  u === 3 ? "fff7ce" : u === 0 ? "fcd277" : v < 10 ? "ffe69a" : "ffd775",
);
const metalSide = paint(14, 2, 3, 15, (u) => ["fbcf6e", "fdce72", "f5b954"][u]);
const metalBase = paint(19, 2, 6, 6, (u) => u < 2 ? "ffd78f" : "fac470");
const steel = paint(27, 2, 7, 6, (u, v) => {
  if (u >= 2 && u <= 4 && v >= 2 && v <= 3) return u === 3 ? "bb9e77" : "5a4a2a";
  return (u === 0 || v === 0) ? "b1936d" : "876643";
});
const steelSide = paint(36, 2, 4, 6, () => "815637");
const grip = paint(42, 2, 5, 11, (u, v) => {
  if (v % 2 === 0 && v < 10) return u < 2 ? "d08937" : "b46421";
  return ["f7cf7f", "efbd5a", "e7a649", "e39b42", "d2832c"][u];
});
const gripSide = paint(49, 2, 4, 11, (u, v) =>
  v % 2 === 0 && v < 10 ? "a95414" : u < 2 ? "e1993c" : "d88b33",
);
const gripEnd = paint(55, 2, 5, 5, () => "d37d32");
const tip = paint(27, 10, 4, 5, (u, v) => v === 0 || u === 0 ? "fff7ce" : "ffefb5");

const skin = paint(1, 22, 10, 10, (u, v) =>
  v < 3 || (v < 6 && (u === 0 || u === 9)) ? "4a302e" :
    v === 5 && [2, 3, 6, 7].includes(u) ? "302823" :
      v === 7 && [4, 5].includes(u) ? "a55245" : "efb381",
);
const hair = paint(13, 22, 10, 10, (u, v) =>
  v < 6 ? ((u + 2 * v) % 7 === 0 ? "664239" : "4a302e") : "ce8962",
);
const hat = paint(25, 22, 12, 12, (u, v) =>
  (u === 0 || v === 0 ? "b59a70" : "e8cc94"),
);
const shirt = paint(39, 22, 12, 15, (u, v) =>
  v < 2 && u > 3 && u < 8 ? "dcc69b" :
    v > 12 ? "356a62" : u > 8 ? "528b7c" : "639887",
);
const sleeve = paint(53, 22, 8, 10, (u, v) => v > 7 ? "d2bb91" : u > 5 ? "477969" : "639887");
const hand = paint(1, 39, 8, 10, (u) => u < 5 ? "de9e72" : "c88d62");
const pants = paint(11, 39, 8, 15, (u) => u < 6 ? "48556e" : "39465f");
const shoes = paint(21, 39, 8, 10, (u, v) => v > 7 ? "977857" : u > 4 ? "4b3835" : "624841");
const toolPixels = pixels.map((row, y) => y < 19 ? row : row.map(() => [0, 0, 0, 0]));

const round = (value) => Number(value.toFixed(5));
const coordinates = (arr, scale, offset) => arr.map((n, axis) => round(n * scale + offset[axis]));
function makeModel(name, png, textureName) {
  const model = {
    meta: { format_version: "5.0", model_format: "bedrock", box_uv: false },
    name, model_identifier: name, visible_box: [4, 4, 1],
    resolution: { width: atlasSize, height: atlasSize },
    elements: [], groups: [], outliner: [], animations: [],
    textures: [{
      uuid: randomUUID(), id: "0", name: textureName,
      width: atlasSize, height: atlasSize, uv_width: atlasSize, uv_height: atlasSize,
      source: `data:image/png;base64,${png.toString("base64")}`,
      internal: true, saved: true, visible: true, use_as_default: true,
    }],
  };
  const bones = new Map();
  function bone(id, origin, parent, rotation = [0, 0, 0]) {
    const uuid = randomUUID();
    const node = { uuid, isOpen: false, children: [] };
    model.groups.push({ uuid, name: id, origin, rotation, export: true, visibility: true, shade: true });
    (parent ? bones.get(parent).children : model.outliner).push(node);
    bones.set(id, node);
  }
  function cube(parent, id, from, to, front, side = front, cap = side, origin = from, rotation = [0, 0, 0]) {
    const uuid = randomUUID();
    const faces = Object.fromEntries([
      ["north", front], ["south", front], ["east", side], ["west", side], ["up", cap], ["down", cap],
    ].map(([face, uv]) => [face, { uv, texture: 0 }]));
    const element = {
      uuid, name: id, type: "cube", from, to, origin, rotation,
      box_uv: false, autouv: 0, shade: true, faces,
    };
    model.elements.push(element);
    bones.get(parent).children.push(uuid);
    return element;
  }
  function animate(name, length, loop, channels) {
    const animators = {};
    for (const [id, paths] of Object.entries(channels)) {
      const uuid = bones.get(id).uuid;
      const keyframes = Object.entries(paths).flatMap(([channel, keys]) => keys.map(([time, x, y, z]) => ({
        channel, time, uuid: randomUUID(), interpolation: "linear", color: -1,
        data_points: [{ x: String(x), y: String(y), z: String(z) }],
      })));
      animators[uuid] = { name: id, type: "bone", keyframes };
    }
    model.animations.push({ uuid: randomUUID(), name, length, loop, snapping: 20, override: false, animators });
  }
  return { model, bone, cube, animate };
}

function buildTool(asset, parent, offset = [0, 0, 0], scale = 1) {
  const point = (xyz) => coordinates(xyz, scale, offset);
  const hinge = [0, 3.1, 0];
  asset.bone("sea_tongs_root", point([0, 0, 0]), parent);
  asset.bone("left_jaw", point(hinge), "sea_tongs_root");
  asset.bone("right_jaw", point(hinge), "sea_tongs_root");
  function part(bone, name, from, to, front, side, cap, pivot = from, angle = 0) {
    asset.cube(bone, name, point(from), point(to), front, side, cap, point(pivot), [0, 0, angle]);
  }
  part("sea_tongs_root", "hinge_pin", [-0.94, 2.49, -0.66], [0.94, 3.71, 0.66], steel, steelSide);
  for (const sign of [-1, 1]) {
    const suffix = sign < 0 ? "left" : "right";
    const bone = `${suffix}_jaw`;
    const stagger = sign * 0.31;
    function piece(id, from, to, a, b, c, pivot, angle) {
      const lo = sign < 0 ? -to[0] : from[0];
      const hi = sign < 0 ? -from[0] : to[0];
      part(bone, `${id}_${suffix}`, [lo, ...from.slice(1)], [hi, ...to.slice(1)],
        a, b, c, pivot && [sign * pivot[0], pivot[1], pivot[2]], sign * (angle ?? 0));
    }
    piece("crossed_lever", [-0.42, -0.1, stagger - 0.27], [0.42, 4.33, stagger + 0.27],
      metalBase, metalSide, metalBase, hinge, -18);
    piece("jaw_shoulder", [0.11, 3.9, -0.51], [1.34, 5.15, 0.51], metalBase, metalSide, metalBase);
    piece("long_jaw", [0.035, 4.86, -0.46], [1.58, 9.91, 0.46],
      sign < 0 ? gold : goldOther, metalSide, metalBase);
    piece("beveled_tip", [0.10, 9.72, -0.40], [1.23, 10.76, 0.40],
      tip, metalSide, tip, [0.63, 9.95, 0], 5);
    piece("collar", [-1.66, 0.39, stagger - 0.61], [-0.08, 1.32, stagger + 0.61],
      steel, steelSide, steelSide, [-0.87, 0.68, stagger], -9);
    piece("ribbed_grip", [-1.58, -4.65, stagger - 0.65], [-0.22, 0.55, stagger + 0.65],
      grip, gripSide, gripEnd, [-0.9, 0.55, stagger], -4);
  }
}

function keyZ(keys, sign) {
  return keys.map(([time, value]) => [time, 0, 0, sign * value]);
}
const jawClips = {
  ready: [0.18, "hold", [[0, 0], [0.10, 8], [0.18, 13]]],
  aim_idle: [0.8, "loop", [[0, 13], [0.8, 13]]],
  sneak: [0.8, "loop", [[0, 13], [0.8, 13]]],
  catch_tap: [0.60, "once", [[0, 0], [0.10, 14], [0.16, 14], [0.22, 0], [0.60, 0]]],
  catch_release: [0.55, "once", [[0, 13], [0.09, 14], [0.17, 0], [0.55, 0]]],
  hit_recover: [1, "once", [[0, 13], [0.10, 0], [0.24, 5], [0.42, 0], [1, 0]]],
};
const jawChannels = (keys) => ({
  left_jaw: { rotation: keyZ(keys, 1) }, right_jaw: { rotation: keyZ(keys, -1) },
});

function buildPlayer(asset) {
  const { bone, cube } = asset;
  bone("player_root", [0, 0, 0]);
  bone("body", [0, 12, 0], "player_root");
  cube("body", "torso", [-4, 12, -2.05], [4, 24, 2.05], shirt);
  bone("head", [0, 24, 0], "body");
  const face = cube("head", "face", [-4, 24, -4], [4, 32, 4], skin, hair, hair);
  face.faces.south.uv = hair;
  cube("head", "hat_brim", [-4.65, 30.4, -4.75], [4.65, 31.05, 4.6], hat);
  cube("head", "hat_top", [-3.8, 31.02, -3.85], [3.8, 33.35, 3.85], hat);
  for (const [side, sign] of [["right", 1], ["left", -1]]) {
    const x = sign * 6;
    bone(`${side}_arm`, [x, 22, 0], "body");
    cube(`${side}_arm`, `${side}_sleeve`, [x - 1.95, 16.7, -1.9], [x + 1.95, 24, 1.9], sleeve);
    bone(`${side}_forearm`, [x, 17.1, 0], `${side}_arm`);
    cube(`${side}_forearm`, `${side}_forearm_skin`, [x - 1.44, 12.6, -1.47], [x + 1.44, 17.18, 1.47], hand);
    bone(`${side}_hand`, [x, 12.6, 0], `${side}_forearm`);
    cube(`${side}_hand`, `${side}_palm`, [x - 1.18, 11.42, -1.16], [x + 1.18, 13.78, 1.16], hand);
    const leg = sign * 2;
    bone(`${side}_leg`, [leg, 12, 0], "player_root");
    cube(`${side}_leg`, `${side}_pants`, [leg - 1.96, 2.7, -1.98], [leg + 1.96, 12, 1.98], pants);
    cube(`${side}_leg`, `${side}_boot`, [leg - 1.92, 0, -2.47], [leg + 1.92, 2.8, 1.92], shoes);
  }
}

// Columns: torso height, torso pitch/roll, head pitch, right/left leg pitch,
// then tool X/Y/Z and pitch/yaw/roll in player-root space.
const idle = [0, 0, 0, 0, 0, 0, 0, 16.55, -6.75, -72, 0, 0];
const aim = [-1.25, -14, -2, 20, -18, 20, 0, 17.3, -8.3, -94, 0, -3];
const aimBreath = [-1.15, -15, -1, 21, -18, 20, 0, 17.45, -8.4, -96, 0, -2];
const reach = [-1.08, -23, -3, 33, 16, -25, 0.35, 16.05, -11.8, -113, -3, -4];
const recoil = [-0.5, -13, -1, 16, 7, -10, 0.18, 16.7, -9.3, -98, -2, -2];
const caught = [-0.25, -5, 0, 13, 4, -6, 0, 17.8, -7.7, -78, 0, 0];
const playerClips = {
  ready: [[0, idle], [0.08, [-0.52, -7, -1, 10, -10, 12, 0, 17.05, -7.3, -84, 0, -1]], [0.18, aim]],
  aim_idle: [[0, aim], [0.4, aimBreath], [0.8, aim]],
  sneak: [
    [0, aim], [0.2, [-0.75, -15, 0, 21, 2, 0, 0.1, 17.5, -8.55, -95, 0, 0]],
    [0.4, [-1.25, -14, 2, 21, 21, -18, 0, 17.3, -8.3, -95, 0, 3]],
    [0.6, [-0.75, -15, 0, 21, 0, 2, -0.1, 17.5, -8.55, -95, 0, 0]], [0.8, aim],
  ],
  catch_tap: [
    [0, idle], [0.10, aim], [0.16, aimBreath], [0.22, reach],
    [0.30, recoil], [0.38, caught], [0.60, idle],
  ],
  catch_release: [[0, aim], [0.09, aimBreath], [0.17, reach], [0.25, recoil], [0.33, caught], [0.55, idle]],
  hit_recover: [
    [0, aim], [0.10, [-0.8, 16, -14, -22, 24, -31, 1.5, 20.6, -4.65, -55, 14, -16]],
    [0.24, [-1.8, 6, 11, -10, -13, 30, -1.3, 18.1, -5.95, -70, -10, 12]],
    [0.42, [-2.1, -19, -6, 29, 30, -30, 0.6, 15.65, -7.9, -110, 4, -7]],
    [0.66, [-0.8, -8, 1, 9, -11, 12, 0, 16.65, -7.15, -88, 0, 0]], [1, idle],
  ],
};

function interpolate(keys, time) {
  const next = keys.findIndex(([keyTime]) => keyTime > time);
  if (next < 0) return keys.at(-1).slice(1);
  const [from, ...start] = keys[next - 1];
  const [to, ...end] = keys[next];
  return start.map((value, axis) => MathUtils.lerp(value, end[axis], (time - from) / (to - from)));
}

const radians = MathUtils.degToRad;
const angles = (x, y, z) => new Quaternion().setFromEuler(new Euler(radians(x), radians(y), radians(z), "ZYX"));
const degrees = (rotation) => new Euler().setFromQuaternion(rotation, "ZYX").toArray().slice(0, 3).map(MathUtils.radToDeg);
const upperLength = 4.9;
const lowerLength = 4.5;

function legFloor(pitch) {
  const angle = radians(pitch);
  const outerZ = pitch >= 0 ? 1.92 : -2.47;
  return 12 - 12 * Math.cos(angle) - outerZ * Math.sin(angle);
}

function armOrientation(from, to, referenceX) {
  const y = from.clone().sub(to).normalize();
  const z = referenceX.clone().cross(y).normalize();
  const x = y.clone().cross(z);
  return new Quaternion().setFromRotationMatrix(new Matrix4().makeBasis(x, y, z));
}

let maxGripError = 0;
function solveArm(sign, body, bodyPosition, toolPosition, toolRotation, jawOpening) {
  const hinge = new Vector3(0, 3.1, 0);
  const jaw = angles(0, 0, sign * jawOpening);
  // Each handle crosses the hinge and belongs to the opposite jaw.
  const target = new Vector3(sign * 1.83, -2.25, -sign * 0.31)
    .sub(hinge).applyQuaternion(jaw).add(hinge).applyQuaternion(toolRotation).add(toolPosition);
  const shoulder = new Vector3(sign * 6, 10, 0).applyQuaternion(body).add(bodyPosition);
  const axis = target.clone().sub(shoulder);
  const distance = Math.min(axis.length(), upperLength + lowerLength - 0.001);
  maxGripError = Math.max(maxGripError, axis.length() - distance);
  axis.normalize();
  const pole = new Vector3(sign, -1.65, 0.75);
  pole.addScaledVector(axis, -pole.dot(axis)).normalize();
  const along = (upperLength ** 2 - lowerLength ** 2 + distance ** 2) / (2 * distance);
  const bend = Math.sqrt(Math.max(0, upperLength ** 2 - along ** 2));
  const elbow = shoulder.clone().addScaledVector(axis, along).addScaledVector(pole, bend);
  const wrist = shoulder.clone().addScaledVector(axis, distance);
  const referenceX = new Vector3(1, 0, 0);
  const upper = armOrientation(shoulder, elbow, referenceX);
  const lower = armOrientation(elbow, wrist, referenceX);
  const palm = toolRotation.clone().multiply(jaw);
  return [
    degrees(body.clone().invert().multiply(upper)),
    degrees(upper.clone().invert().multiply(lower)),
    degrees(lower.clone().invert().multiply(palm)),
  ];
}

function playerChannels(poses, jawKeys, length, includeMount) {
  const timestamps = new Set([...poses.map(([time]) => time), ...jawKeys.map(([time]) => time)]);
  for (let i = 0; i / 60 < length; i++) timestamps.add(round(i / 60));
  const channels = {};
  function set(bone, channel, values, time) {
    const paths = channels[bone] ??= {};
    const keys = paths[channel] ??= [];
    const previous = keys.at(-1);
    const continuous = values.map((n, i) =>
      channel === "rotation" && previous ? previous[i + 1] + MathUtils.euclideanModulo(n - previous[i + 1] + 180, 360) - 180 : n,
    );
    keys.push([time, ...continuous.map(round)]);
  }

  for (const time of [...timestamps].sort((a, b) => a - b)) {
    const [height, pitch, roll, head, rightLeg, leftLeg, x, y, z, toolPitch, toolYaw, toolRoll] =
      interpolate(poses.map(([t, values]) => [t, ...values]), time);
    const [jawOpening] = interpolate(jawKeys, time);
    const body = angles(pitch, 0, roll);
    const toolPosition = new Vector3(x, y, z);
    const toolRotation = angles(toolPitch, toolYaw, toolRoll);
    set("player_root", "position", [0, -Math.min(legFloor(rightLeg), legFloor(leftLeg)), 0], time);
    set("body", "position", [0, height, 0], time);
    set("body", "rotation", [pitch, 0, roll], time);
    set("head", "rotation", [head, 0, 0], time);
    set("right_leg", "rotation", [rightLeg, 0, 0], time);
    set("left_leg", "rotation", [leftLeg, 0, 0], time);
    for (const [side, sign] of [["right", 1], ["left", -1]]) {
      const arm = solveArm(sign, body, new Vector3(0, 12 + height, 0), toolPosition, toolRotation, jawOpening);
      for (const [index, joint] of ["arm", "forearm", "hand"].entries()) {
        set(`${side}_${joint}`, "rotation", arm[index], time);
      }
    }
    if (includeMount) {
      set("sea_tongs_root", "position", [x - idle[6], y - idle[7], z - idle[8]], time);
      set("sea_tongs_root", "rotation", [toolPitch, toolYaw, toolRoll], time);
    }
  }
  return channels;
}

const toolPng = encodePng(toolPixels, atlasSize, atlasSize);
const playerPng = encodePng(pixels, atlasSize, atlasSize);
const tool = makeModel("sea_tongs", toolPng, "sea_tongs_texture.png");
const player = makeModel("shore_player", playerPng, "shore_player_atlas.png");
const linked = makeModel("shore_player_tongs_preview", playerPng, "shore_player_atlas.png");
buildTool(tool);
buildPlayer(player);
buildPlayer(linked);
buildTool(linked, "player_root", idle.slice(6, 9));

for (const [name, [length, loop, keys]] of Object.entries(jawClips)) {
  tool.animate(`animation.sea_tongs.${name}`, length, loop, jawChannels(keys));
  const { sea_tongs_root, ...bodyChannels } = playerChannels(playerClips[name], keys, length, true);
  player.animate(`animation.shore_player.${name}`, length, loop, bodyChannels);
  linked.animate(`animation.shore_preview.${name}`, length, loop, {
    ...bodyChannels, sea_tongs_root,
    ...jawChannels(keys),
  });
}
if (maxGripError > 0.05) throw new Error(`A grip target exceeds arm reach by ${maxGripError.toFixed(2)} units`);

function save(dir, filename, { model }) {
  writeFileSync(join(dir, filename), `${JSON.stringify(model, null, 2)}\n`);
}
save(toolDir, "sea_tongs.bbmodel", tool);
save(playerDir, "shore_player.bbmodel", player);
save(previewDir, "shore_player_tongs.bbmodel", linked);
writeFileSync(join(textureDir, "sea_tongs_texture.png"), toolPng);
writeFileSync(join(playerDir, "shore_player_atlas.png"), playerPng);
