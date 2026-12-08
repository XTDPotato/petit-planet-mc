export const crab = Object.freeze({
  species: "xbgd:shore_crab",
  item: "xbgd:shore_crab_specimen",
  model: "geometry.xbgd.shore_crab",
  heldModel: "geometry.xbgd.shore_crab_specimen",
  min: 1050,
  max: 1800,
  reference: 1425,
});

export const inspectMotion = Object.freeze({
  draw: 0.46, stow: 0.38, visibleAt: 0.20, shrinkAt: 0.05, hideAt: 0.33,
});

export function easeInspect(progress) {
  const t = Math.max(0, Math.min(1, progress));
  return t * t * t * (10 + t * (-15 + 6 * t));
}

export function inspectStowScale(time) {
  return 1 - easeInspect((time - inspectMotion.shrinkAt) / (inspectMotion.hideAt - inspectMotion.shrinkAt));
}

export function spawnShoreCrab(id, random = Math.random) {
  const roll = random();
  if (!id || !(roll >= 0 && roll < 1)) throw new RangeError("Expected a unique id and a random value in [0, 1)");
  const size = crab.min + Math.floor(roll * (crab.max - crab.min + 1));
  return { id, species: crab.species, size };
}

export function specimenScale(size) {
  if (!Number.isInteger(size) || size < crab.min || size > crab.max) throw new RangeError("Invalid crab size");
  return size / crab.reference;
}

// Use inside the game's capture transaction, after checking eligibility and inventory space.
export function captureShoreCrab(entity, record, capturedAt) {
  if (entity.species !== crab.species || entity.captured) return null;
  const newBest = !record || entity.size > record.bestSize;
  const target = {
    id: entity.id, type: crab.item, species: entity.species, size: entity.size,
    model: crab.heldModel, scale: specimenScale(entity.size), count: 1,
  };
  return {
    entity: { ...entity, captured: true },
    item: target,
    record: {
      firstAt: record?.firstAt ?? capturedAt,
      count: (record?.count ?? 0) + 1,
      bestSize: newBest ? entity.size : record.bestSize,
      bestAt: newBest ? capturedAt : record.bestAt,
    },
    newBest,
  };
}

export function initialInspectState() {
  return { phase: null, time: 0, specimenId: null };
}

export function updateSpecimenInspect(previous, { specimen, toggle = false, moving = false, dt }) {
  if (!Number.isFinite(dt) || dt < 0) throw new RangeError("dt must be nonnegative seconds");
  let state = previous;
  const item = specimen?.type === crab.item ? specimen : null;
  if (state.specimenId !== item?.id) state = initialInspectState();
  if (item && toggle) {
    if (!state.phase) state = { phase: "draw", time: 0, specimenId: item.id };
    else if (state.phase === "hold") state = { ...state, phase: "stow", time: 0 };
  }
  if (state.phase === "draw" || state.phase === "stow") {
    const time = state.time + dt;
    if (time < inspectMotion[state.phase]) state = { ...state, time };
    else if (state.phase === "draw") state = { ...state, phase: "hold", time: 0 };
    else state = initialInspectState();
  }
  const { phase, time } = state;
  const visible = phase === "hold" || (phase === "draw" && time >= inspectMotion.visibleAt) ||
    (phase === "stow" && time < inspectMotion.hideAt);
  return {
    state, upperClip: phase && `inspect_${phase}`,
    legClip: phase && moving ? "inspect_walk" : null,
    displayTarget: visible ? item : null,
    displayScale: visible ? specimenScale(item.size) * (phase === "stow" ? inspectStowScale(time) : 1) : 0,
  };
}
