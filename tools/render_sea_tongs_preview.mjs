import { spawnSync } from "node:child_process";
import { mkdtemp, rm, writeFile } from "node:fs/promises";
import { join, resolve } from "node:path";
import { tmpdir } from "node:os";
import { fileURLToPath } from "node:url";
import { motion } from "../models/Bedrock/items/sea_tongs/sea_tongs_control.mjs";

const renderHome = process.env.BB_RENDER_HOME ?? join(process.env.LOCALAPPDATA, "blockbench-mcp-headless", "render");
const pluginHome = process.env.BB_MCP_HOME ?? join(process.env.LOCALAPPDATA, "blockbench-mcp-plugin");

if (process.argv[2] !== "--render") {
  const buildDir = await mkdtemp(join(renderHome, "tongs-build-"));
  try {
    const build = await Bun.build({
      entrypoints: [fileURLToPath(import.meta.url)],
      outdir: buildDir,
      naming: "[name].mjs",
      target: "node",
      packages: "external",
      plugins: [{
        name: "blockbench-render-engine",
        setup(builder) {
          builder.onResolve({ filter: /^bbengine:/ }, ({ path }) => ({
            path: join(pluginHome, "headless", "render", "engine", `${path.slice(9)}.ts`),
          }));
        },
      }],
    });
    if (!build.success) throw new Error(build.logs.join("\n"));
    const result = spawnSync("node", [
      build.outputs[0].path, "--render", resolve(process.argv[2] ?? "."), ...process.argv.slice(3),
    ], { stdio: "inherit" });
    if (result.status !== 0) throw result.error ?? new Error("Preview renderer failed");
  } finally {
    await rm(buildDir, { recursive: true });
  }
} else {
  const render = process.argv.includes("--crab") ? (await import("./render_shore_crab_preview.mjs")).renderShoreCrab :
    process.argv.includes("--vanilla") ? renderVanilla : renderPreview;
  await render(process.argv[3]);
}

async function renderVanilla(root) {
  const { loadModel, findClip } = await import("bbengine:load");
  const { createStage, measureBounds } = await import("bbengine:stage");
  const { createFrameRenderer } = await import("bbengine:gpu");
  const { encodePng } = await import("bbengine:png");
  const { PerspectiveCamera } = await import("three/webgpu");
  const previewDir = join(root, "preview");
  const width = 576;
  const height = 576;
  const fps = 30;
  const gpu = await createFrameRenderer({ width, height, supersample: 1, toneMapping: "none", exposure: 1, background: "#242831" });
  const workDir = await mkdtemp(join(tmpdir(), "shore-vanilla-preview-"));
  const shots = [
    ["held_idle", 0.8], ["ready", motion.ready], ["aim_idle", 0.8],
    ["sneak", 1.84], ["aim_idle", 0.6],
    ["catch_success", motion.liftStart], ["catch_obtain", motion.obtain], ["held_idle", 0.8],
  ];
  const keyframes = new Map([[0, 0], [2, 0], [3, 0.23], [5, motion.close], [6, 0.45], [7, 0]]);
  try {
    const sheetInputs = [];
    for (const skin of ["steve", "alex"]) {
      for (const view of ["third", "first"]) {
        const actor = await loadModel(join(previewDir, `shore_player_tongs_${skin}_${view}.bbmodel`), { textureFilter: "nearest" });
        const namedClip = (name) => findClip(actor.clips, `animation.xbgd.sea_tongs.${skin}.${view}.${name}`);
        const restTransforms = [];
        actor.root.traverse((node) => restTransforms.push([node, node.position.clone(), node.quaternion.clone(), node.scale.clone()]));
        function resetPose() {
          for (const [node, position, quaternion, scale] of restTransforms) {
            node.position.copy(position);
            node.quaternion.copy(quaternion);
            node.scale.copy(scale);
          }
        }
        const bounds = measureBounds(actor.root, actor.play(namedClip("catch_obtain")), [0, 0.27, motion.obtain]);
        resetPose();
        const stage = await createStage({
          model: actor.root, bounds, width, height, azimuth: 31, elevation: 10, renderer: gpu.renderer,
          camera: { orthographic: true, fov: 32, padding: 1.2, fit: "box", view: "three-quarter" },
          lighting: { preset: "studio", ground: "none", shadows: false, groundColor: "#393c42" },
        });
        stage.aim(31);
        const eye = new PerspectiveCamera(73, width / height, 0.045, 10);
        eye.position.set(0, 25.9 / 16, -0.25 / 16);
        eye.lookAt(0, 16 / 16, -18 / 16);
        const camera = view === "third" ? stage.camera : eye;
        let frame = 0;
        try {
          for (const [index, [name, duration]] of shots.entries()) {
            resetPose();
            const poser = actor.play(namedClip(name));
            if (keyframes.has(index)) {
              poser.pose(keyframes.get(index));
              const still = join(workDir, `${skin}-${view}-shot-${index}.png`);
              await writeFile(still, encodePng(await gpu.render(stage.scene, camera), width, height));
              sheetInputs.push(still);
            }
            for (let i = 0; i < Math.ceil(duration * fps); i++) {
              poser.pose(i / fps);
              const pixels = await gpu.render(stage.scene, camera);
              const file = join(workDir, `${view}-${String(frame++).padStart(4, "0")}.png`);
              await writeFile(file, encodePng(pixels, width, height));
            }
          }
        } finally {
          stage.dispose();
          actor.dispose();
        }
      }
      runFfmpeg([
        "-framerate", String(fps), "-i", join(workDir, "third-%04d.png"),
        "-framerate", String(fps), "-i", join(workDir, "first-%04d.png"),
        "-filter_complex", "[0:v][1:v]hstack,format=yuv420p",
        "-c:v", "libx264", "-crf", "17", "-movflags", "+faststart", join(previewDir, `sea_tongs_vanilla_${skin}.mp4`),
      ]);
    }
    const filters = Array.from({ length: sheetInputs.length / keyframes.size }, (_, row) => {
      const inputs = Array.from({ length: keyframes.size }, (_, col) => `[s${row * keyframes.size + col}]`).join("");
      return `${inputs}hstack=inputs=${keyframes.size}[row${row}]`;
    });
    runFfmpeg([
      ...sheetInputs.flatMap((file) => ["-i", file]),
      "-filter_complex", [
        ...sheetInputs.map((_, i) => `[${i}:v]scale=288:288:flags=lanczos[s${i}]`),
        ...filters,
        `${filters.map((_, row) => `[row${row}]`).join("")}vstack=inputs=${filters.length}`,
      ].join(";"),
      "-frames:v", "1", "-threads", "1", join(previewDir, "sea_tongs_vanilla_cases.png"),
    ]);
  } finally {
    await gpu.dispose();
    await rm(workDir, { recursive: true });
  }
}

async function renderPreview(root) {
  const { loadModel, findClip } = await import("bbengine:load");
  const { createStage, measureBounds } = await import("bbengine:stage");
  const { createFrameRenderer } = await import("bbengine:gpu");
  const { encodePng } = await import("bbengine:png");
  const { MeshBasicMaterial } = await import("three/webgpu");
  const previewDir = join(root, "preview");
  const stillModel = join(root, "models", "Bedrock", "items", "sea_tongs", "sea_tongs.bbmodel");
  const iconPath = join(root, "textures", "items", "sea_tongs_icon.png");
  const model = await loadModel(stillModel, { textureFilter: "nearest" });
  const actor = await loadModel(join(previewDir, "shore_player_tongs.bbmodel"), { textureFilter: "nearest" });
  const materials = [];
  const materialMap = new Map();
  model.root.traverse((node) => {
    if (!node.isMesh) return;
    node.material = (Array.isArray(node.material) ? node.material : [node.material]).map((old) => {
      if (!materialMap.has(old)) {
        const material = new MeshBasicMaterial({ map: old.map, alphaTest: 0.1 });
        materials.push(material);
        materialMap.set(old, material);
      }
      return materialMap.get(old);
    });
    if (node.material.length === 1) node.material = node.material[0];
  });

  const width = 640;
  const height = 640;
  const gpu = await createFrameRenderer({ width, height, supersample: 1, toneMapping: "none", exposure: 1 });
  const workDir = await mkdtemp(join(tmpdir(), "shore-preview-"));
  try {
    async function stage(asset, bounds, azimuth, elevation, preset, padding = 1.16) {
      const scene = await createStage({
        model: asset.root, bounds, width, height, azimuth, elevation, renderer: gpu.renderer,
        camera: { orthographic: true, fov: 32, padding, fit: "box", view: "three-quarter" },
        lighting: { preset, ground: "none", shadows: false, groundColor: "#393c42" },
      });
      scene.aim(azimuth);
      return scene;
    }
    async function picture(scene, file) {
      const pixels = await gpu.render(scene.scene, scene.camera);
      await writeFile(file, encodePng(pixels, width, height));
    }

    const toolBounds = measureBounds(model.root, undefined, [0]);
    for (const [filename, azimuth, roll] of [
      ["sea_tongs_palette.png", 0, 0],
      ["sea_tongs_three_quarter.png", 31, 0],
      ["icon.png", 16, 38],
    ]) {
      const still = await stage(model, toolBounds, azimuth, roll ? 5 : 11, "flat", roll ? 1.3 : 1.16);
      try {
        still.camera.rotateZ(roll * Math.PI / 180);
        await picture(still, filename === "icon.png" ? join(workDir, filename) : join(previewDir, filename));
      } finally {
        still.dispose();
      }
    }
    runFfmpeg(["-i", join(workDir, "icon.png"), "-vf", "scale=64:64:flags=lanczos", "-frames:v", "1", iconPath]);

    const fps = 30;
    const shots = [
      ["ready", 0.18, 34, 1],
      ["aim_idle", 0.8, 34, 1],
      ["sneak", 0.8, 34, 1],
      ["catch_release", 0.55, 34, 0.65],
      ["catch_tap", 0.60, 5, 0.65],
      ["hit_recover", 1, 34, 0.85],
    ];
    let frame = 0;
    const frameName = () => join(workDir, `frame-${String(frame++).padStart(4, "0")}.png`);
    for (const [name, duration, azimuth, speed] of shots) {
      const poser = actor.play(findClip(actor.clips, `animation.shore_preview.${name}`));
      const count = Math.ceil(duration * fps / speed);
      const times = Array.from({ length: count + 1 }, (_, i) => Math.min(i * speed / fps, duration));
      const scene = await stage(actor, measureBounds(actor.root, poser, times), azimuth, 13, "studio", 1.13);
      try {
        for (const time of times) {
          poser.pose(time);
          await picture(scene, frameName());
        }
      } finally {
        scene.dispose();
      }
    }
    runFfmpeg([
      "-framerate", String(fps), "-i", join(workDir, "frame-%04d.png"),
      "-filter_complex", "color=c=0x242831:s=640x640:r=30[bg];[bg][0:v]overlay=shortest=1,format=yuv420p",
      "-c:v", "libx264", "-crf", "17", "-movflags", "+faststart", join(previewDir, "sea_tongs_two_hands.mp4"),
    ]);
  } finally {
    model.dispose();
    actor.dispose();
    for (const material of materials) material.dispose();
    await gpu.dispose();
    await rm(workDir, { recursive: true });
  }
}

function runFfmpeg(args) {
  const result = spawnSync("ffmpeg", ["-hide_banner", "-loglevel", "error", "-y", ...args], { stdio: "inherit" });
  if (result.status !== 0) throw result.error ?? new Error("FFmpeg failed");
}
