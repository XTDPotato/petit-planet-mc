import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import { mkdir, mkdtemp, rm, writeFile } from "node:fs/promises";
import { join } from "node:path";
import { tmpdir } from "node:os";
import { loadModel, findClip } from "bbengine:load";
import { createStage, measureBounds } from "bbengine:stage";
import { createFrameRenderer } from "bbengine:gpu";
import { encodePng } from "bbengine:png";
import { PerspectiveCamera, Vector3 } from "three/webgpu";
import { crab, inspectMotion, specimenScale } from "../models/Bedrock/entities/shore_crab/shore_crab.mjs";
import { motion } from "../models/Bedrock/items/sea_tongs/sea_tongs_control.mjs";

function ffmpeg(...args) {
  const result = spawnSync("ffmpeg", ["-hide_banner", "-loglevel", "error", "-y", ...args], { stdio: "inherit" });
  if (result.status !== 0) throw result.error ?? new Error("FFmpeg failed");
}

export async function renderShoreCrab(root) {
  const preview = join(root, "preview");
  const assets = join(root, "models", "Bedrock", "entities", "shore_crab");
  const work = await mkdtemp(join(tmpdir(), "shore-crab-render-"));
  const size = 480;
  const fps = 30;
  const gpu = await createFrameRenderer({
    width: size, height: size, supersample: 1, toneMapping: "none", exposure: 1, background: "#2b3038",
  });
  const textureFilter = "nearest";

  async function stage(model, bounds, azimuth, elevation, padding) {
    const result = await createStage({
      model: model.root, bounds, width: size, height: size, azimuth, elevation, renderer: gpu.renderer,
      camera: { orthographic: true, fov: 32, padding, fit: "box", view: "three-quarter" },
      lighting: { preset: "studio", ground: "none", shadows: false, groundColor: "#2b3038" },
    });
    result.aim(azimuth);
    return result;
  }
  async function picture(scene, camera, file, renderer = gpu) {
    const pixels = await renderer.render(scene, camera);
    await writeFile(file, encodePng(pixels, size, size));
  }
  async function renderActor(skin, view, capture, stillsOnly = false) {
    const file = capture ? `shore_crab_tongs_${skin}_${view}` : `shore_crab_${skin}_${view}`;
    const actor = await loadModel(join(preview, `${file}.bbmodel`), { textureFilter });
    const prefix = `animation.xbgd.${capture ? "sea_tongs" : "shore_crab"}.${skin}.${view}`;
    const clip = (name) => findClip(actor.clips, `${prefix}.${name}`);
    const rest = [];
    actor.root.traverse((node) => rest.push([node, node.position.clone(), node.quaternion.clone(), node.scale.clone()]));
    const reset = () => {
      for (const [node, position, quaternion, scale] of rest) {
        node.position.copy(position);
        node.quaternion.copy(quaternion);
        node.scale.copy(scale);
      }
    };
    const framing = capture ? "catch_obtain" : "inspect_hold";
    const bounds = measureBounds(actor.root, actor.play(clip(framing)), [0.23]);
    reset();
    const world = await stage(actor, bounds, capture ? 32 : -38, 12, 1.24);
    const eye = new PerspectiveCamera(72, 1, 0.045, 10);
    eye.position.set(0, 25.9 / 16, -0.25 / 16);
    eye.lookAt(-3 / 16, 17 / 16, -18 / 16);
    const camera = view === "first" ? eye : world.camera;
    let groundCrab;
    const caughtCrab = capture && actor.root.getObjectByName("preview_caught_shell");
    if (capture) {
      groundCrab = await loadModel(join(assets, "shore_crab.bbmodel"), { textureFilter });
      actor.play(clip("catch_success")).pose(motion.close + 0.01);
      actor.root.updateMatrixWorld(true);
      const contact = caughtCrab.getWorldPosition(new Vector3());
      groundCrab.root.position.set(contact.x, 0, contact.z);
      groundCrab.root.rotation.y = Math.PI;
      world.scene.add(groundCrab.root);
    }
    const shots = capture ? [
      ["aim_idle", 0.48],
      ["catch_success", motion.liftStart, motion.close - 0.025],
      ["catch_obtain", motion.obtain, [0.55, (motion.shrinkStart + motion.shrinkEnd) / 2, motion.shrinkEnd]],
      ["held_idle", 0.52],
    ] : [
      ["inspect_draw", inspectMotion.draw, 0.34],
      ["inspect_hold", 1.10, 0.23],
      [view === "third" ? "inspect_walk_preview" : "inspect_hold", 1.44, 0.18],
      ["inspect_stow", inspectMotion.stow, 0.205],
    ];
    let frame = 0;
    const strip = [];
    try {
      if (capture) {
        const obtain = actor.play(clip("catch_obtain"));
        for (const [time, expected] of [[0.78, 1], [0.88, 0.89648], [0.98, 0.5], [1.08, 0.10352], [1.18, 0]]) {
          obtain.pose(time);
          for (const axis of ["x", "y", "z"]) {
            assert(Math.abs(caughtCrab.scale[axis] - expected) < 0.002,
              `Invalid capture scale ${caughtCrab.scale[axis]} at ${time}s`);
          }
        }
      } else {
        const specimen = actor.root.getObjectByName("crab_root");
        const pose = actor.play(clip("inspect_stow"));
        for (const [time, expected] of [[0, 1], [0.12, 0.89648], [0.19, 0.5], [0.26, 0.10352], [0.33, 0]]) {
          pose.pose(time);
          assert(Math.abs(specimen.scale.x - expected) < 0.0001, `Invalid stow scale at ${time}s`);
        }
      }
      if (!capture && view === "third") {
        const [leftArm, rightArm, specimen, leg] = ["leftArm", "rightArm", "crab_root", "leftLeg"].map((name) =>
          actor.root.getObjectByName(name));
        const pose = actor.play(clip("inspect_walk_preview"));
        pose.pose(0);
        actor.root.updateMatrixWorld(true);
        const arms = [leftArm, rightArm, specimen].map((node) => node.matrixWorld.clone());
        const legStart = leg.quaternion.clone();
        for (const time of [0.18, 0.36, 0.54, 0.71]) {
          pose.pose(time);
          actor.root.updateMatrixWorld(true);
          [leftArm, rightArm, specimen].forEach((node, i) => assert(node.matrixWorld.equals(arms[i])));
        }
        pose.pose(0.18);
        assert(leg.quaternion.angleTo(legStart) > 0.3);
      }
      for (const [index, [name, duration, stillTime]] of shots.entries()) {
        reset();
        const pose = actor.play(clip(name));
        const applyPose = (time) => {
          pose.pose(time);
          if (groundCrab) {
            const onGround = name === "aim_idle" || (name === "catch_success" && time < motion.close);
            groundCrab.root.visible = onGround;
            caughtCrab.visible = !onGround &&
              (name === "catch_success" || (name === "catch_obtain" && time < motion.shrinkEnd));
            // Keep the closure-tick swap exact after the loader resamples the stepped track.
            if (name === "catch_success") caughtCrab.scale.setScalar(onGround ? 0 : 1);
          }
        };
        const stillTimes = Array.isArray(stillTime) ? stillTime : stillTime === undefined ? [] : [stillTime];
        for (const [stillIndex, time] of stillTimes.entries()) {
          const still = join(work, `${file}-${index}-${stillIndex}.png`);
          applyPose(time);
          await picture(world.scene, camera, still);
          strip.push(still);
        }
        if (stillsOnly) continue;
        const count = Math.ceil(duration * fps);
        for (let i = 0; i < count; i++) {
          applyPose(i === count - 1 ? duration - 0.001 : i / fps);
          const image = join(work, `${file}-${String(frame++).padStart(4, "0")}.png`);
          await picture(world.scene, camera, image);
        }
      }
      return { file, strip };
    } finally {
      world.dispose();
      groundCrab?.dispose();
      actor.dispose();
    }
  }

  try {
    const model = await loadModel(join(assets, "shore_crab.bbmodel"), { textureFilter });
    const bounds = measureBounds(model.root, undefined, [0]);
    const lineup = await stage(model, bounds, -29, 30, 1.52);
    try {
      const iconDir = join(root, "textures", "items");
      await mkdir(iconDir, { recursive: true });
      ffmpeg("-i", join(preview, "shore_crab_three_quarter.png"), "-vf", "scale=64:64:flags=lanczos",
        "-frames:v", "1", "-threads", "1", join(iconDir, "shore_crab_icon.png"));
      const sizes = [crab.min, crab.reference, crab.max];
      const sizeFrames = [];
      for (const length of sizes) {
        model.root.scale.setScalar(specimenScale(length));
        const file = join(work, `size-${length}.png`);
        await picture(lineup.scene, lineup.camera, file);
        sizeFrames.push(file);
      }
      ffmpeg(...sizeFrames.flatMap((file) => ["-i", file]), "-filter_complex", "hstack=inputs=3",
        "-frames:v", "1", "-threads", "1", join(preview, "shore_crab_sizes.png"));
    } finally {
      lineup.dispose();
      model.dispose();
    }
    const stillsOnly = process.argv.includes("--stills");
    const sheet = [];
    for (const [capture, skin] of [[false, "steve"], [false, "alex"], [true, "steve"]]) {
      const third = await renderActor(skin, "third", capture, stillsOnly);
      const first = await renderActor(skin, "first", capture, stillsOnly);
      if (!capture) sheet.push(...third.strip, ...first.strip);
      else {
        const captureSheet = [...third.strip, ...first.strip];
        ffmpeg(...captureSheet.flatMap((file) => ["-i", file]), "-filter_complex",
          `xstack=inputs=${captureSheet.length}:layout=${captureSheet.map((_, i) =>
            `${i % third.strip.length * size}_${Math.floor(i / third.strip.length) * size}`).join("|")}`,
          "-frames:v", "1", "-threads", "1", join(preview, "shore_crab_catch_cases.png"));
      }
      if (stillsOnly) continue;
      const name = capture ? "catch" : `inspect_${skin}`;
      ffmpeg("-framerate", String(fps), "-i", join(work, `${third.file}-%04d.png`),
        "-framerate", String(fps), "-i", join(work, `${first.file}-%04d.png`),
        "-filter_complex", "[0:v][1:v]hstack,format=yuv420p",
        "-c:v", "libx264", "-crf", "17", "-movflags", "+faststart", join(preview, `shore_crab_${name}.mp4`));
    }
    const layout = sheet.map((_, i) => `${i % 4 * 240}_${Math.floor(i / 4) * 240}`).join("|");
    ffmpeg(...sheet.flatMap((file) => ["-i", file]), "-filter_complex",
      `${sheet.map((_, i) => `[${i}:v]scale=240:240[s${i}];`).join("")}${sheet.map((_, i) => `[s${i}]`).join("")}xstack=inputs=${sheet.length}:layout=${layout}`,
      "-frames:v", "1", "-threads", "1", join(preview, "shore_crab_inspect_cases.png"));
  } finally {
    await gpu.dispose();
    await rm(work, { recursive: true });
  }
}
