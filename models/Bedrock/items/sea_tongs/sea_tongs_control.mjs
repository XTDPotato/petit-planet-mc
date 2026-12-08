export const motion = Object.freeze({
  ready: 0.18,
  close: 0.19,
  liftStart: 0.33,
  recover: 0.82,
  stow: 1.08,
  shrinkStart: 0.78,
  shrinkEnd: 1.18,
  obtain: 1.48,
  hit: 1,
  holdSpeed: 0.35,
});

export function catchObtainScale(time) {
  if (time <= motion.shrinkStart) return 1;
  if (time >= motion.shrinkEnd) return 0;
  const t = (motion.shrinkEnd - time) / (motion.shrinkEnd - motion.shrinkStart);
  return t * t * t * (10 + t * (-15 + 6 * t));
}

export function initialSeaTongsState() {
  return { phase: "held_idle", time: 0, wasHeld: false, releaseQueued: false, caughtTarget: null };
}

export function updateSeaTongs(previous, { equipped, held, moving, dt, hit = false, resolveCapture }) {
  if (!Number.isFinite(dt) || dt < 0) throw new RangeError("dt must be nonnegative seconds");
  if (!equipped) {
    return {
      state: initialSeaTongsState(), upperClip: null, legClip: null, toolClip: null,
      movementScale: 1, capture: false, capturedNow: null, displayTarget: null, displayScale: 0,
    };
  }

  const state = { ...previous, wasHeld: held };
  function enter(phase) {
    state.phase = phase;
    state.time = 0;
    state.releaseQueued = false;
  }

  if (hit && !state.caughtTarget && state.phase !== "hit_held" && state.phase !== "hit_recover") {
    const raised = ["ready", "aim_idle", "catch_release"].includes(state.phase);
    enter(raised ? "hit_recover" : "hit_held");
  } else if (state.phase === "held_idle" && held && !previous.wasHeld) {
    enter("ready");
  } else if (state.phase === "ready" && !held) {
    state.releaseQueued = true;
  } else if (state.phase === "aim_idle" && !held) {
    enter("catch_release");
  }

  if (state.phase === "ready") {
    state.time += dt;
    dt = 0;
    if (state.time >= motion.ready) {
      dt = state.time - motion.ready;
      enter(state.releaseQueued ? "catch_release" : "aim_idle");
    }
  }

  let capture = false;
  let capturedNow = null;
  if (state.phase === "catch_release") {
    const before = state.time;
    state.time += dt;
    capture = before < motion.close && state.time >= motion.close;
    // The game adapter confirms and claims the actual target on the closure tick.
    if (capture) {
      capturedNow = resolveCapture?.() ?? null;
      state.caughtTarget = capturedNow;
    }
    if (state.caughtTarget && state.time >= motion.liftStart) {
      const elapsed = state.time - motion.liftStart;
      enter("catch_obtain");
      state.time = elapsed;
    } else if (state.time >= motion.recover) {
      enter("held_idle");
    }
  } else if (state.phase === "hit_recover" || state.phase === "hit_held") {
    state.time += dt;
    if (state.time >= motion.hit) enter("held_idle");
  }
  if (state.phase === "catch_obtain") {
    if (previous.phase === "catch_obtain") state.time += dt;
    if (state.time >= motion.obtain) {
      enter("held_idle");
      state.caughtTarget = null;
    }
  }

  const aiming = state.phase === "aim_idle";
  const slow = held && (state.phase === "ready" || aiming);
  const shrink = state.phase === "catch_obtain" ? catchObtainScale(state.time) : 1;
  const displayTarget = shrink > 0 ? state.caughtTarget : null;
  return {
    state,
    upperClip: state.phase,
    legClip: held && aiming && moving ? "sneak" : null,
    toolClip: ["held_idle", "hit_held"].includes(state.phase) ? null : state.phase,
    movementScale: slow ? motion.holdSpeed : 1,
    capture,
    capturedNow,
    displayTarget,
    displayScale: displayTarget ? (displayTarget.scale ?? 1) * shrink : 0,
  };
}
