"""Validate cuboid UV rectangles and compute bitmap texels per model unit."""

from collections.abc import Sequence
from math import isfinite
from numbers import Real
from typing import Literal

Face = Literal["north", "south", "east", "west", "up", "down"]
FACE_AXES: dict[Face, tuple[int, int]] = {
    "north": (0, 1), "south": (0, 1),
    "east": (2, 1), "west": (2, 1),
    "up": (0, 2), "down": (0, 2),
}


def _finite(value: float, field: str) -> float:
    if isinstance(value, Real) and not isinstance(value, bool):
        try:
            result = float(value)
        except OverflowError:
            pass
        else:
            if isfinite(result):
                return result
    raise ValueError(f"{field} must contain finite numbers")


def _vector(values: Sequence[float], length: int, field: str) -> tuple[float, ...]:
    try:
        coordinates = tuple(values)
    except TypeError as exc:
        raise ValueError(f"{field} requires {length} coordinates") from exc
    if len(coordinates) != length:
        raise ValueError(f"{field} requires {length} coordinates")
    return tuple(_finite(value, field) for value in coordinates)


def uv_density(
    face: Face,
    lo: Sequence[float],
    hi: Sequence[float],
    uv: Sequence[float] | None,
    logical_size: Sequence[float],
    bitmap_size: Sequence[float],
    rotation: float = 0,
) -> tuple[float, float] | None:
    if not isinstance(face, str) or face not in FACE_AXES:
        raise ValueError(f"unknown cuboid face {face!r}")
    low, high = _vector(lo, 3, "lo"), _vector(hi, 3, "hi")
    extents = tuple(b - a for a, b in zip(low, high))
    if any(length < 0 or not isfinite(length) for length in extents):
        raise ValueError("invalid cuboid bounds")

    width, height = _vector(logical_size, 2, "logical_size")
    pixels_x, pixels_y = _vector(bitmap_size, 2, "bitmap_size")
    if min(width, height, pixels_x, pixels_y) <= 0:
        raise ValueError("texture dimensions must be positive")
    angle = _finite(rotation, "rotation")
    if angle % 90:
        raise ValueError("rotation must be a multiple of 90 degrees")
    if uv is None:
        return None

    u0, v0, u1, v1 = _vector(uv, 4, "uv")
    if not (0 <= min(u0, u1) <= max(u0, u1) <= width
            and 0 <= min(v0, v1) <= max(v0, v1) <= height):
        raise ValueError("UV rectangle exceeds logical texture bounds")
    u_span, v_span = abs(u1 - u0), abs(v1 - v0)
    u_axis, v_axis = FACE_AXES[face]
    if angle % 180:
        u_axis, v_axis = v_axis, u_axis
    if min(u_span, v_span, extents[u_axis], extents[v_axis]) <= 0:
        raise ValueError("visible faces and UV rectangles must have positive spans")
    return ((u_span / width) * pixels_x / extents[u_axis],
            (v_span / height) * pixels_y / extents[v_axis])
