"""Fixed automated probes for the UV checker ablation and its regression suite."""

import importlib.util
import json
import math
from pathlib import Path
import random
import subprocess
import sys


def expect_error(call, *args):
    try:
        call(*args)
    except ValueError:
        return
    raise AssertionError(f"did not reject {args!r}")


def eq(actual, expected):
    if actual is None or expected is None:
        if actual is not expected:
            raise AssertionError((actual, expected))
    elif len(actual) != 2 or not all(math.isclose(a, b) for a, b in zip(actual, expected)):
        raise AssertionError((actual, expected))


def stress(check):
    randomizer = random.Random(879)
    axes = {"north": (0, 1), "south": (0, 1), "east": (2, 1),
            "west": (2, 1), "up": (0, 2), "down": (0, 2)}
    for _ in range(400):
        face = randomizer.choice(sorted(axes))
        turn = randomizer.randrange(-16, 16)
        lo = tuple(randomizer.randint(-12, 0) for _ in range(3))
        lengths = tuple(randomizer.uniform(0.15, 20) for _ in range(3))
        hi = tuple(a + b for a, b in zip(lo, lengths))
        lw, lh = randomizer.randint(16, 64), randomizer.randint(16, 64)
        bw, bh = randomizer.randint(16, 256), randomizer.randint(16, 256)
        u1, u2 = randomizer.sample(range(lw + 1), 2)
        v1, v2 = randomizer.sample(range(lh + 1), 2)
        u_axis, v_axis = axes[face][::(-1 if turn % 2 else 1)]
        expected = (abs(u2 - u1) * bw / lw / lengths[u_axis],
                    abs(v2 - v1) * bh / lh / lengths[v_axis])
        eq(check(face, lo, hi, (u1, v1, u2, v2), (lw, lh), (bw, bh), turn * 90), expected)
    expect_error(check, "north", (0, 0, 0), (1, 1, 1), (0, 0, 9, 1), (8, 8), (8, 8))


def probe_file(path, stress_only=False):
    spec = importlib.util.spec_from_file_location("candidate_uv", path)
    module = importlib.util.module_from_spec(spec)
    sys.modules[spec.name] = module
    spec.loader.exec_module(module)
    check = module.uv_density
    if stress_only:
        stress(check)
        return

    results = {"compile": True}
    base = ("north", (0, 0, 0), (4, 8, 16), (0, 0, 4, 8), (16, 16), (16, 16))

    def call(**changes):
        names = ("face", "lo", "hi", "uv", "logical", "bitmap")
        return check(*(changes.get(name, value) for name, value in zip(names, base)),
                     changes.get("rotation", 0))

    def mappings():
        for face, expected in (("north", (1, 1)), ("south", (1, 1)), ("east", (.25, 1)),
                               ("west", (.25, 1)), ("up", (1, .5)), ("down", (1, .5))):
            eq(call(face=face), expected)

    def scaling():
        eq(call(logical=(16, 32), bitmap=(32, 128)), (2, 4))
        eq(call(face="up", logical=(32, 16), bitmap=(16, 32)), (.5, 1))

    def quarters():
        for angle in (-450, -90, 90, 270, 450):
            eq(call(rotation=angle), (.5, 2))
        for angle in (-360, 180, 720):
            eq(call(rotation=angle), (1, 1))
        expect_error(check, *base, 45)

    def flipped():
        eq(call(uv=(4, 8, 0, 0)), (1, 1))
        eq(call(hi=(4, 8, 0)), (1, 1))
        eq(call(uv=None), None)

    def malformed():
        for args in (
            ("no-face", *base[1:]),
            (base[0], (0, 0), *base[2:]),
            (*base[:2], (4, math.inf, 16), *base[3:]),
            (*base[:2], (4, True, 16), *base[3:]),
            (*base[:3], (0, 0, math.nan, 8), *base[4:]),
            (*base[:4], (True, 16), base[5]),
            (*base, False),
        ):
            expect_error(check, *args)

    def bounds():
        for args in (
            (*base[:3], (-1, 0, 4, 8), *base[4:]),
            (*base[:3], (17, 0, 4, 8), *base[4:]),
            (*base[:3], (4, 0, 4, 8), *base[4:]),
            (*base[:2], (4, 8, -1), *base[3:]),
            (*base[:2], (4, 0, 16), *base[3:]),
            (*base[:4], (0, 16), base[5]),
            (*base[:5], (16, -1)),
        ):
            expect_error(check, *args)

    def reproducibility():
        stress(check)
        subprocess.run([sys.executable, "-I", "-O", __file__, str(path), "--stress"],
                       capture_output=True, check=True, timeout=10)

    for name, probe in (("axes", mappings), ("non_square", scaling), ("rotations", quarters),
                        ("flips_and_planes", flipped), ("input_types", malformed),
                        ("bounds", bounds), ("stress", reproducibility)):
        try:
            probe()
        except Exception as exc:
            results[name] = f"{type(exc).__name__}: {exc}"
        else:
            results[name] = True
    return results


if __name__ == "__main__":
    result = probe_file(Path(sys.argv[1]).resolve(), "--stress" in sys.argv[2:])
    print(json.dumps(result))
