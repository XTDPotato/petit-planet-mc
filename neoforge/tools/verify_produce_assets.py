"""Verify the twenty Petit Planet harvest models in processed resources."""

import base64
import math
from pathlib import Path
import sys

from verify_assets import png_size, read_json, require, verify_inventory


PRODUCE_IDS = (
    "apple", "avocado", "bamboo_shoot", "cactus_fruit", "mango", "plum",
    "plant_37", "plant_62", "plant_47", "plant_57", "plant_67", "plant_17",
    "plant_12", "plant_42", "plant_32", "plant_27", "plant_22", "plant_52",
    "tomato", "plant_2",
)
SIDES = {"north", "east", "south", "west", "up", "down"}
OFFSET = (8, 0, 8)


def vector(values, size):
    return len(values) == size and all(isinstance(value, (float, int)) and math.isfinite(value)
                                        for value in values)


def same_coordinates(authored, baked, offset):
    return vector(authored, 3) and vector(baked, 3) and all(
        math.isclose(a + d, b, abs_tol=1e-5) for a, b, d in zip(authored, baked, offset, strict=True))


def verify_variant(assets: Path, source_file: Path, name: str) -> None:
    source = read_json(source_file)
    context = source_file.name
    require(source["meta"]["model_format"] == "bedrock", f"{context}: expected Bedrock authoring format")
    [texture] = source["textures"]
    atlas = assets / "textures/item/misc" / f"{name}.png"
    data_url = "data:image/png;base64,"
    require(texture["source"].startswith(data_url)
            and base64.b64decode(texture["source"][len(data_url):], validate=True) == atlas.read_bytes(),
            f"{context}: baked texture differs from embedded PNG")
    size = png_size(atlas)
    require(size == (texture.get("uv_width") or source["resolution"]["width"],
                     texture.get("uv_height") or source["resolution"]["height"])
            and all(0 < edge <= 64 for edge in size), f"{context}: expected a matching pixel-art atlas")

    model = read_json(assets / "models/item/misc" / f"{name}.json")
    require(model["textures"]["skin"] == f"xbgd:item/misc/{name}", f"{context}: wrong baked atlas reference")
    cubes = source["elements"]
    elements = model["elements"]
    require(cubes and len(cubes) == len(elements), f"{context}: stale or empty geometry")
    require(len({cube["name"] for cube in cubes}) == len(cubes), f"{context}: duplicate cuboid names")
    for cube, element in zip(cubes, elements, strict=True):
        part = f"{context}/{cube['name']}"
        require(cube["type"] == "cube" and cube["name"] == element["name"],
                f"{part}: expected a matching cuboid")
        for coordinate in ("from", "to"):
            require(same_coordinates(cube[coordinate], element[coordinate], OFFSET)
                    and all(-16 <= value <= 32 for value in element[coordinate]),
                    f"{part}: stale or invalid {coordinate} coordinates")
        lengths = [b - a for a, b in zip(element["from"], element["to"], strict=True)]
        require(min(lengths) >= 0 and sum(length > 0 for length in lengths) >= 2,
                f"{part}: expected a cuboid or a single flat plane")

        axis_angles = [(axis, angle) for axis, angle in zip("xyz", cube.get("rotation", (0, 0, 0)),
                                                             strict=True) if angle]
        rotation = element.get("rotation")
        if rotation is not None:
            require(axis_angles == [(rotation["axis"], rotation["angle"])]
                    and rotation["angle"] in (-45, -22.5, 22.5, 45)
                    and same_coordinates(cube["origin"], rotation["origin"], OFFSET),
                    f"{part}: stale or unsupported rotation")
        else:
            require(not axis_angles, f"{part}: missing rotation")

        faces = {side: face for side, face in cube["faces"].items() if face.get("texture") is not None}
        require(bool(faces) and faces.keys() <= SIDES and faces.keys() == element["faces"].keys(),
                f"{part}: unresolved or missing faces")
        for side, face in faces.items():
            baked = element["faces"][side]
            uv = face["uv"]
            require(face["texture"] == 0 and vector(uv, 4)
                    and all(0 <= value <= size[i % 2] for i, value in enumerate(uv))
                    and uv[0] != uv[2] and uv[1] != uv[3], f"{part}/{side}: invalid texture coordinates")
            require(baked["texture"] == "#skin" and vector(baked["uv"], 4)
                    and all(math.isclose(value * 16 / size[i % 2], baked["uv"][i], abs_tol=1e-5)
                            for i, value in enumerate(uv))
                    and (face.get("rotation") or 0) == baked.get("rotation", 0),
                    f"{part}/{side}: stale baked UV")


def verify_produce(resources: Path) -> int:
    assets = resources / "assets/xbgd"
    sources = Path(__file__).resolve().parents[1] / "src/modelInputs/misc"
    names = read_json(resources / "xbgd-model-names.json")
    entries = {row["id"]: row for row in read_json(resources / "xbgd-misc-models.json")}
    models = assets / "models/item"
    for registry_id in PRODUCE_IDS:
        name = names.get(registry_id, registry_id)
        try:
            label = entries[registry_id]["zh"]
            inventory = read_json(models / f"{registry_id}.json")
            classic = f"xbgd:item/misc/{name}"
            detail_file = sources / f"{label}_v2.json"
            verify_variant(assets, sources / f"{label}.json", name)
            if detail_file.is_file():
                verify_variant(assets, detail_file, f"{name}_v2")
                require(inventory["base"] == {"loader": "xbgd:item_style", "classic": {"parent": classic},
                                              "detailed": {"parent": f"{classic}_v2"}},
                        "runtime held styles do not select the two authored models")
            else:
                require(inventory["base"].get("classic", inventory["base"]) == {"parent": classic},
                        "runtime held style does not select the authored model")
            if registry_id == "bamboo_shoot":
                require(inventory.get("loader") == "neoforge:separate_transforms"
                        and inventory["perspectives"]["gui"] == {"parent": classic},
                        "expected the bamboo shoot's 3D GUI model")
            else:
                verify_inventory(assets, registry_id, f"{name}_icon")
            if name != registry_id:
                require(inventory == read_json(models / f"{name}.json"), "stale registry model alias")
        except (KeyError, OSError, TypeError, ValueError) as exc:
            raise ValueError(f"{registry_id} ({name}): {exc}") from exc
    return len(PRODUCE_IDS)


if __name__ == "__main__":
    print(f"Verified {verify_produce(Path(sys.argv[1]))} produce model exports.")
