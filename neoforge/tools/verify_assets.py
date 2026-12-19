"""Check the food model, animation and GUI contracts in processed resources."""

import base64
import json
from pathlib import Path
from struct import unpack
import sys

from agent_audit_probes import probe_file
from food_uv import uv_density


def require(condition: bool, message: str) -> None:
    if not condition:
        raise ValueError(message)


def read_json(path: Path) -> dict:
    return json.loads(path.read_bytes())


def png_size(path: Path) -> tuple[int, int]:
    with path.open("rb") as stream:
        header = stream.read(24)
    require(header[:16] == b"\x89PNG\r\n\x1a\n\x00\x00\x00\rIHDR" and len(header) == 24,
            f"{path.name}: invalid PNG header")
    return unpack(">II", header[16:24])


def has_elements(model: dict) -> bool:
    if model.get("loader") == "neoforge:composite":
        children = model.get("children", {})
        return bool(children) and all(has_elements(child) for child in children.values())
    return bool(model.get("elements"))


def verify_inventory(assets: Path, name: str, sprite: str) -> None:
    models = assets / "models/item"
    inventory = read_json(models / f"{name}.json")
    gui = inventory.get("perspectives", {}).get("gui", {})
    require(inventory.get("loader") == "neoforge:separate_transforms"
            and inventory.get("gui_light") == "front"
            and gui.get("parent") == "minecraft:item/generated"
            and gui.get("textures", {}).get("layer0") == f"xbgd:item/{sprite}",
            f"{name}: expected a front-lit, separate GUI sprite")
    held = inventory["base"]
    variants = (held,)
    if held.get("loader") == "xbgd:item_style":
        classic, detailed = held["classic"], held["detailed"]
        require(has_elements(detailed) or detailed.get('parent') == classic.get('parent', '') + '_v2',
                f"{name}: detailed model must use the _v2 suffix")
        variants = (classic, detailed)
    for variant in variants:
        if "parent" in variant and not has_elements(variant):
            namespace, path = variant["parent"].split(":", 1)
            require(namespace == "xbgd" and path.startswith("item/"),
                    f"{name}: expected a local held model")
            variant = read_json(assets / "models" / f"{path}.json")
        require(has_elements(variant), f"{name}: held view has no 3D geometry")


def verify_food(assets: Path, geometry_path: Path, registry_id: str) -> None:
    name = geometry_path.name.removesuffix(".geo.json")
    geometry = read_json(geometry_path)["minecraft:geometry"]
    require(len(geometry) == 1, f"{name}: expected a single Bedrock geometry")
    [model] = geometry
    description = model["description"]
    require(description["identifier"] == f"geometry.xbgd.{name}", f"{name}: incorrect geometry ID")
    logical = (description["texture_width"], description["texture_height"])
    textures = assets / "textures/item"
    bitmap = png_size(textures / f"{name}_model.png")
    require(bitmap == logical, f"{name}: Bedrock atlas {bitmap} disagrees with geometry {logical}")
    item_name = name.removesuffix("_v2")
    icon = f"{item_name}_icon"
    require(png_size(textures / f"{icon}.png") == (32, 32), f"{name}: GUI icon must be 32x32")

    for item in {item_name, registry_id}:
        verify_inventory(assets, item, icon)

    bones = {bone["name"] for bone in model["bones"]}
    require("food" in bones, f"{name}: missing food bone")
    cube_count = 0
    for bone in model["bones"]:
        for cube in bone.get("cubes", ()):
            cube_count += 1
            low = cube["origin"]
            high = [x + width for x, width in zip(low, cube["size"], strict=True)]
            require(cube["uv"], f"{name}: cube without visible UV faces")
            for face, texture in cube["uv"].items():
                u, v = texture["uv"]
                du, dv = texture["uv_size"]
                uv_density(face, low, high, (u, v, u + du, v + dv), logical, bitmap)
    require(cube_count > 0, f"{name}: empty geometry")

    clips = read_json(assets / f"animations/foods/{name}.animation.json")["animations"]
    for animation in ("draw", "hold", "stow", "eat"):
        clip = clips[f"animation.{name}.{animation}"]
        require(clip["animation_length"] > 0 and clip["bones"] and set(clip["bones"]) <= bones,
                f"{name}: {animation} needs a positive duration and valid bone tracks")
    require(clips[f"animation.{name}.hold"]["loop"] is True, f"{name}: hold must loop")


def verify_shore_assets(assets: Path) -> None:
    for item in ("sea_tongs", "shore_crab_specimen", "orange_spotted_shore_crab_specimen"):
        icon = f"{item}_icon"
        edge = 32 if item == "sea_tongs" else 64
        require(png_size(assets / f"textures/item/{icon}.png") == (edge, edge),
                f"{item}: expected the {edge}x{edge} GUI sprite")
        verify_inventory(assets, item, icon)

    clips = read_json(assets / "animation/sea_tongs.json")
    for skin in ("steve", "alex"):
        for view in ("first", "third"):
            profile = f"{skin}_{view}"
            for clip in ("held_idle", "ready", "aim_idle", "catch_release", "catch_obtain"):
                require(bool(clips[profile][clip]), f"empty animation: {profile}/{clip}")


def verify_fishing_rod(assets: Path) -> None:
    for name, size in {"fishing_reel": (48, 48), "fishing_reel_glow": (34, 34),
                       "fishing_reel_mouse": (14, 16)}.items():
        require(png_size(assets / f"textures/gui/guide/{name}.png") == size,
                f"{name}: unexpected fishing HUD layer size")
    rig = read_json(assets / "animations/fishing_rod.rig.json")
    sections = rig["sections"]
    require(len(sections) == 4, "fishing rod needs four articulated shaft sections")
    require(sum(len(section["guides"]) for section in sections) == 6,
            "fishing cord needs six animated guide points")
    counts = []
    for suffix in ("", "_v2"):
        stem = "fishing_rod" + suffix
        require(png_size(assets / f"textures/item/fishing_rod_model{suffix}.png") == (32, 32),
                f"{stem}: expected an independent 32x32 atlas")
        geometry = read_json(assets / f"geo/{stem}.geo.json")["minecraft:geometry"][0]
        bones = {bone["name"]: bone for bone in geometry["bones"]}
        require(bones["crank"]["parent"] == "reel" and bones["crank_hand"]["parent"] == "crank",
                f"{stem}: hand contact must follow the independent crank")
        clips = read_json(assets / f"animations/{stem}.animation.json")["animations"]
        require(clips["animation.fishing_rod.crank"]["loop"] is True and
                set(clips["animation.fishing_rod.crank"]["bones"]) == {"crank"},
                f"{stem}: crank must loop without rotating the reel casing")
        pull = clips["animation.fishing_rod.pull"]["bones"]
        parent = "rod"
        for section in sections:
            name = section["name"]
            require(bones[name]["parent"] == parent and bones[name]["cubes"] and name in pull,
                    f"{stem}: broken shaft hierarchy at {name}")
            for index in range(1, len(section["guides"]) + 1):
                anchor = bones[f"{name}_line_{index}"]
                require(anchor["parent"] == name and not anchor.get("cubes"),
                        f"{stem}: line anchors should follow the shaft without baked cord geometry")
            parent = name
        require(bones["float"]["parent"] == parent and bones["float_mouth_contact"]["parent"] == "float",
                f"{stem}: missing float or anchor contact")
        model = read_json(assets / f"models/item/{stem}.json")
        model = model.get("base", model)
        for part in ("", "_held", "_crank", "_float", *("_" + section["name"] for section in sections)):
            name = f"fishing_rod{part}{suffix}"
            segment = model if not part else read_json(assets / f"models/item/{name}.json")
            require(segment.get("render_type") == "minecraft:solid",
                    f"{name}: rod geometry must not use the transparent item pass")
        cubes = model["elements"]
        require(all(-16 <= v <= 32 for cube in cubes for key in ("from", "to") for v in cube[key]),
                f"{stem}: assembled Java item exceeds model coordinate limits")
        require(not any(cube["name"] in {"float_line", "cord"} for cube in cubes),
                f"{stem}: cord must be rendered independently")
        counts.append(len(cubes))
    require(counts[0] < counts[1], "MC and detailed rods should use different geometry budgets")


def verify_food_details(resources: Path) -> None:
    meals = {meal["id"]: meal for meal in read_json(resources / "xbgd-foods.json")}
    details = read_json(resources / "xbgd-food-details.json")
    items = read_json(resources / "xbgd-item-info.json")
    # This older local drink has no matching BWIKI item page.
    require(meals.keys() - details.keys() <= {"dish_recipe_152"}, "missing food detail entries")
    for key, detail in details.items():
        require(detail["kind"] and detail["source"] and (detail.get("description") or
                items.get(key, {}).get("description")), f"{key}: incomplete food description")
        if key in meals:
            require(detail["strength"] == meals[key]["strength"] and detail["rarity"] - 1 == meals[key]["quality"],
                    f"{key}: published food metadata disagrees with in-game strength or quality")
        if detail.get("effect"):
            require(bool(detail.get("effectSummary")), f"{key}: missing food effect explanation")
    rice_cake = details["dish_recipe_50"]
    require(rice_cake["ingredients"].split("、") ==
            ["紫色稻米 × 1", "绿色水果 × 1", "红色水果 × 1", "黄色水果 × 1"]
            and rice_cake["effect"] == "大力播洒 二阶 × 8次",
            "three-color rice cake lost its ingredient qualities or effect count")

    lang = resources / "assets/xbgd/lang"
    chinese = read_json(lang / "zh_cn.json")
    english = read_json(lang / "en_us.json")
    fields_by_kind = {
        "food": ("description", "category", "kind", "difficulty", "cookware", "ingredients", "traits",
                 "seasoning", "cookingTime", "effect", "effectSummary", "source", "cuisine", "group", "recipeSource"),
        "item": ("category", "description", "acquireMethod", "foodTraits", "cuisine", "effect"),
    }
    for kind, records in (("food", details), ("item", items)):
        for item_id, record in records.items():
            name_key = f"item.xbgd.{item_id}"
            require(chinese.get(name_key) and english.get(name_key), f"{item_id}: missing localized item name")
            for field in fields_by_kind[kind]:
                original = record.get(field, "")
                if not original.strip():
                    continue
                key = f"detail.xbgd.{kind}.{item_id}.{field}"
                require(chinese.get(key) == original, f"{key}: Chinese text differs from source")
                require(bool(english.get(key, "").strip()), f"{key}: missing English translation")
    prefixes = ("item.xbgd.", "block.xbgd.", "detail.xbgd.", "screen.xbgd.item_info.")
    keys = {key for key in chinese.keys() | english.keys() if key.startswith(prefixes)}
    for key in keys:
        require(bool(chinese.get(key)) and bool(english.get(key)), f"{key}: missing Chinese or English text")
        require(not any("\u3400" <= ch <= "\u9fff" for ch in english[key]), f"{key}: Chinese text in English catalog")


def verify_creature_icon(assets: Path, name: str, sprite: str) -> None:
    require(png_size(assets / f"textures/item/{sprite}.png") == (32, 32), f"{name}: expected a 32x32 icon")
    model = read_json(assets / f"models/item/{name}.json")
    for view in (model, model.get("base", model), model.get("perspectives", {}).get("gui", model)):
        require(not view.get("elements"), f"{name}: placeholder should not have custom geometry")
    require(model.get("gui_light") == "front", f"{name}: GUI icon needs front lighting")
    for view in (model.get("base", model), model.get("perspectives", {}).get("gui", model)):
        require(view.get("parent") == "minecraft:item/generated"
                and view.get("textures", {}).get("layer0") == f"xbgd:item/{sprite}",
                f"{name}: expected original-art sprite")


def verify_creature_data(resources: Path) -> None:
    assets = resources / "assets/xbgd"
    locales = [read_json(assets / f"lang/{lang}.json") for lang in ("zh_cn", "en_us")]
    shore = read_json(resources / "xbgd-shore.json")
    fish = read_json(resources / "xbgd-fish-observations.json")
    fish_ids = {row["id"] for row in read_json(resources / "xbgd-aquatic.json")}
    require(set(fish) <= fish_ids, "unknown fish in observation index")
    prefix = "detail.xbgd.fish.observation."
    shore_ids = {row["id"] for row in shore}
    require(len(shore_ids) == len(shore) == 47, "incomplete shore catalog or duplicated ID")
    shore_tag = read_json(resources / "data/xbgd/tags/item/backpack/beasts/shore.json")
    require({f"xbgd:{name}" for name in shore_ids} <= set(shore_tag["values"]),
            "shore species missing from backpack")
    for row in shore:
        name = row["id"]
        verify_creature_icon(assets, name, name + "_icon")
        require((row["min"] is None and row["max"] is None)
                or 0 < row["min"] <= row["max"], f"{name}: invalid shore length")
        require(row["tool"] == "tongs" and row["seasons"]
                and set(row["seasons"]) <= {"all", "spring", "summer", "autumn", "winter"},
                f"{name}: invalid coastal catch conditions")
        require(not row["sell"] or sorted(row["sell"]) == row["sell"]
                and len(row["sell"]) == 3 and row["recordedPrice"] == row["sell"][-1],
                f"{name}: invalid coastal prices")
    by_id = {row["id"]: row for row in shore}
    require(by_id["shore_hermit_crab"]["sell"] == [25, 28, 32]
            and by_id["shore_hermit_crab"]["min"] == 540
            and by_id["shore_hermit_crab"]["max"] == 900
            and by_id["shore_fiddler_crab"]["time"] == "day"
            and by_id["shore_fiddler_crab"]["weather"] == "rain"
            and by_id["shore_mantis_shrimp"]["seasons"] == ["spring"]
            and by_id["shore_striped_hermit_crab"]["region"] == "hexia_islet"
            and by_id["shore_purple_scallop"]["region"] == "taffeh_islet",
            "Starnook coastal regression")
    for ground in ("rock", "sand"):
        spawns = read_json(resources / f"data/xbgd/neoforge/biome_modifier/intertidal_{ground}.json")["spawners"]
        require({x["type"] for x in spawns} ==
                {f"xbgd:{r['id']}" for r in shore if r["ground"] in (ground, "both")},
                f"{ground}: mismatched coastal spawn roster")
    for name in shore_ids:
        parts = read_json(assets / f"mesh/creature/{name}.json")
        require(parts and all(not part["glow"] and len(part["pivot"]) == 3 and part["faces"]
                              and all(len(f) == 23 and all(0 <= uv <= 1 for j in range(6, 23, 5) for uv in f[j:j+2])
                                      for f in part["faces"]) for part in parts)
                and (assets / f"textures/entity/shore/{name}.png").is_file(),
                f"{name}: missing coastal Bedrock mesh or skin")
    require(any(part["name"] == "shell_lid" for part in read_json(assets / "mesh/creature/shore_pearl_oyster.json")),
            "Coastal bivalve has no articulated lid")
    for lang, common in zip(("zh_cn", "en_us"), locales):
        labels = read_json(resources / f"assets/xbgd_shore/lang/{lang}.json")
        for row in shore:
            name = row["id"]
            require(all(labels.get(f"{kind}.xbgd.{name}") for kind in ("item", "entity")),
                    f"{name}: missing {lang} shore names")
            require("%s" in common.get("detail.xbgd.shore.description." + row["habitat"], ""),
                    f"{name}: missing localized shore description fallback")
            if row["quality"] is not None:
                require(common.get("detail.xbgd.shore.grade." + str(row["quality"])), f"{name}: missing grade label")
        for row in [*fish.values(), *shore]:
            for field in ("habitat", "region", "time", "weather", "version"):
                value = row.get(field)
                require(value is None or common.get(prefix + field + "." + value),
                        f"{lang}: untranslated {field} {value}")


def verify_land(resources: Path) -> None:
    assets = resources / "assets/xbgd"
    rows = read_json(resources / "xbgd-land.json")
    tag = read_json(resources / "data/xbgd/tags/item/backpack/beasts/land.json")
    spawns = read_json(resources / "data/xbgd/neoforge/biome_modifier/land_creatures.json")
    ids = {f"xbgd:{r['id']}" for r in rows}
    clips = read_json(assets / "animation/creature_locomotion.animation.json")["animations"]
    for clip in ("flight", "step", "trunk"):
        animation = clips["animation.creature." + clip]
        require(animation["loop"] and animation["animation_length"] == 1, f"{clip}: invalid motion loop")
        for bone in animation["bones"].values():
            rotation = bone["rotation"]
            require(rotation["0.0"] == rotation["1.0"] and len(rotation) > 2
                    and all(len(v) == 3 for v in rotation.values()), f"{clip}: discontinuous motion track")
    require(len(ids) == len(rows) == 97 and ids == set(tag["values"])
            and ids == {e["type"] for e in spawns["spawners"]}, "incomplete terrestrial registry")
    require(sum(r.get("observedGrade") is not None for r in rows) == 68, "incomplete terrestrial observations")
    for row in rows:
        id_ = row["id"]
        require((row["min"] is None and row["max"] is None)
                or 0 < row["min"] <= row["max"], f"{id_}: invalid terrestrial length")
        for item in (id_, id_ + "_spawn_egg"):
            verify_creature_icon(assets, item, f"land/{id_}")
        mesh = read_json(assets / f"mesh/land/{id_}.json")
        rig = read_json(assets / f"mesh/creature/{id_}.json")
        require(sorted(tuple(f) for part in rig for f in part["faces"]) == sorted(map(tuple, mesh))
                and all(part["name"] and len(part["pivot"]) == 3 for part in rig),
                f"{id_}: rig does not match the Bedrock mesh")
        glow = [part for part in rig if part["glow"]]
        require([part["name"] for part in glow] ==
                (["abdomen"] if id_ in {"bug_firefly", "bug_rimmed_window_firefly", "bug_ju_jiao_xue_ying"} else []),
                f"{id_}: unexpected emissive faces")
        require(bool(mesh) and all(len(f) == 23 and .98 < sum(n*n for n in f[:3]) < 1.02 for f in mesh),
                f"{id_}: missing or invalid Bedrock mesh")
        require(all(0 <= sample <= 1 for f in mesh for j in range(6, 23, 5) for sample in f[j:j+2]),
                f"{id_}: UV outside sprite")
    for lang in ("zh_cn", "en_us"):
        labels = read_json(resources / f"assets/xbgd_land/lang/{lang}.json")
        for row in rows:
            id_ = row["id"]
            for key in (f"item.xbgd.{id_}", f"entity.xbgd.{id_}", f"item.xbgd.{id_}_spawn_egg",
                        f"detail.xbgd.{id_}", f"detail.xbgd.land.group.{row['landGroup']}",
                        f"detail.xbgd.land.habitat.{row['habitat']}"):
                require(labels.get(key), f"{lang}: missing {key}")


def verify_aquatic(resources: Path) -> None:
    assets = resources / "assets/xbgd"
    fish = read_json(resources / "xbgd-aquatic.json")
    ids = {row["id"] for row in fish}
    require(len(fish) == len(ids) == 139 and sum(row["sea"] for row in fish) == 67,
            "expected 72 river and 67 sea species with unique IDs")
    require(len({row["reference"] for row in fish}) == len(fish), "duplicate aquatic reference")
    tag = read_json(resources / "data/xbgd/tags/item/backpack/beasts/aquatic.json")
    require({f"xbgd:{name}" for name in ids} <= set(tag["values"]), "aquatic species missing from backpack tag")
    zh, en = (read_json(resources / f"assets/xbgd_aquatic/lang/{language}.json")
              for language in ("zh_cn", "en_us"))
    for folder in ("geo/shore", "animations/shore", "models/item/shore_parts"):
        require(not any((assets / folder).rglob("*.json")), f"{folder}: prototype models must not ship")
    display = read_json(resources / "xbgd-aquatic-display.json")
    require(set(display) == ids, "expected catch display anchors for the complete aquatic catalog")
    for row in fish:
        name = row["id"]
        key = "item.xbgd." + name
        require(zh.get(key) and en.get(key) and zh.get("detail.xbgd.fish." + name),
                f"{name}: missing localized name or Chinese description")
        require(0 <= row["quality"] <= 4 and 0 <= row["minSize"] <= row["maxSize"] and row["price"] >= 0,
                f"{name}: invalid catalog metadata")
        require((row["minSize"] > 0 and row["price"] > 0) or name == "fish_huang_jin_tu_e_long_tou_yu",
                f"{name}: missing published size range or price")
        verify_creature_icon(assets, name + "_spawn_egg", "aquatic/" + name)
        require(zh[key + "_spawn_egg"] == "\u751f\u6210" + zh[key] and en[key + "_spawn_egg"] == "Spawn " + en[key],
                f"{name}: invalid spawn egg name")
        require(zh["entity.xbgd." + name] == zh[key] and en["entity.xbgd." + name] == en[key],
                f"{name}: mismatched entity name")
        resource = f"aquatic/{name}"
        model = read_json(assets / f"models/item/{name}.json")
        require(model.get("gui_light") == "front"
                and model["perspectives"]["gui"]["textures"]["layer0"] == f"xbgd:item/{resource}",
                f"{name}: GUI must keep its 32x32 icon")
        base = model["base"]
        require(base["textures"]["skin"] == f"xbgd:item/{resource}_skin"
                and png_size(assets / f"textures/item/{resource}_skin.png") == (64, 64),
                f"{name}: wrong model skin")
        [geometry] = read_json(assets / f"geo/{resource}.geo.json")["minecraft:geometry"]
        bones = {bone["name"]: bone for bone in geometry["bones"]}
        require(bones["tail"]["parent"] == "body"
                and len(base["elements"]) == sum(len(bone.get("cubes", [])) for bone in bones.values()),
                f"{name}: runtime model differs from Bedrock geometry")
        require(display[name]["length"] > 0 and len(display[name]["mouth"]) == 3,
                f"{name}: invalid fishing display dimensions")
    require(not any("\u3400" <= c <= "\u9fff" for text in en.values() for c in text),
            "Chinese text in English aquatic catalog")
    for stem, pivot, nose in (("fish_shadow", 4.7, 6.2), ("fish_school_shadow", 2.9, 4.16)):
        counts = []
        for suffix in ("", "_v2"):
            name = stem + suffix
            [geometry] = read_json(assets / f"geo/{name}.geo.json")["minecraft:geometry"]
            bones = {bone["name"]: bone for bone in geometry["bones"]}
            require(bones["tail"]["parent"] == "fish" and bones["tail"]["pivot"][2] == pivot
                    and min(cube["origin"][2] for cube in bones["fish"]["cubes"]) == -nose,
                    f"{name}: tail joint or mouth contact is misplaced")
            clips = read_json(assets / f"animations/{name}.animation.json")["animations"]
            require(set(clips["animation.fish_shadow.swim"]["bones"]) == {"tail"},
                    f"{name}: swim animation should target the tail joint")
            count = 0
            for part in ("body", "tail"):
                model = read_json(assets / f"models/item/{stem}_{part}{suffix}.json")
                require(f"xbgd:item/{name}" in model["textures"].values(), f"{name}: wrong shadow atlas")
                count += len(model["elements"])
            counts.append(count)
        require(counts[0] < counts[1], f"{stem}: detailed shadow must add geometry")


def verify_parcels(assets: Path) -> None:
    for kind in ("aquatic", "land", "crab", "fruit", "food", "tool"):
        counts, bounds = [], []
        for suffix, size in (("", 32), ("_v2", 64)):
            name = f"parcel_{kind}{suffix}"
            model = read_json(assets / f"models/item/{name}.json")
            texture = f"xbgd:item/{name}"
            require(model["textures"].get("skin") == texture and model["textures"].get("particle") == texture,
                    f"{name}: expected its own atlas")
            require(png_size(assets / f"textures/item/{name}.png") == (size, size),
                    f"{name}: expected a painted {size}x{size} atlas")
            elements = model["elements"]
            require(bool(elements), f"{name}: empty model")
            counts.append(len(elements))
            bounds.append(tuple(min(c["from"][axis] for c in elements) for axis in range(3)))
            for cube in elements:
                require(all(0 <= a < b <= 16 for a, b in zip(cube["from"], cube["to"], strict=True)),
                        f"{name}: parcel cube must fit the drop block")
                for face, tile in cube["faces"].items():
                    require(tile["texture"] == "#skin", f"{name}: unbound face")
                    uv_density(face, cube["from"], cube["to"], tile["uv"], (16, 16), (size, size))
        require(bounds[0][1] == bounds[1][1] == 0, f"parcel_{kind}: variants must sit on the ground")
        require(0 < counts[0] <= 10 and counts[0] < counts[1],
                f"parcel_{kind}: the MC model must use fewer cuboids")


def verify_plants(resources: Path) -> int:
    from verify_produce_assets import PRODUCE_IDS

    plants = read_json(resources / "xbgd-plants.json")
    names = read_json(resources / "xbgd-model-names.json")
    assets = resources / "assets/xbgd"
    sources = Path(__file__).resolve().parents[2] / "models/Bedrock/items/plants"
    zh = read_json(assets / "lang/zh_cn.json")
    en = read_json(assets / "lang/en_us.json")
    if sources.is_dir():
        require({path.stem for path in sources.glob("*.bbmodel")} == {row["name"] for row in plants},
            "Plant catalogue and Blockbench project filenames disagree")
    for row in plants:
        registry_id, label = row["id"], row["name"]
        name = names.get(registry_id, registry_id)
        english = en.get(f"item.xbgd.{registry_id}", "")
        require(zh[f"item.xbgd.{registry_id}"] == label and english and english.isascii(),
                f"{name}: missing or inconsistent item name")
        if registry_id == "plant_199":
            weed = read_json(assets / "models/block/weed.json")
            require(weed["elements"] and weed["textures"]["plant"] == "xbgd:item/weed_plant"
                    and png_size(assets / "textures/item/weed_plant.png") == (16, 16)
                    and png_size(assets / "textures/item/plant_199_icon.png") == (32, 32),
                    "Invalid weed patch or harvested weed icon")
            continue
        atlas_file = assets / "textures/item" / f"{name}_plant.png"
        if sources.is_dir():
            source = read_json(sources / f"{label}.bbmodel")
            require(source["meta"]["model_format"] == "bedrock" and source["name"] == label,
                    f"{name}: incorrect Blockbench format or project name")
            [atlas] = source["textures"]
            require(atlas["name"] == atlas_file.name
                    and base64.b64decode(atlas["source"].split(",", 1)[1]) == atlas_file.read_bytes(),
                    f"{name}: exported atlas differs from the authored atlas")
        [bedrock] = read_json(assets / f"geo/plants/{name}.geo.json")["minecraft:geometry"]
        description = bedrock["description"]
        size = png_size(atlas_file)
        require(description["identifier"] == f"geometry.xbgd.{name}"
                and (description["texture_width"], description["texture_height"]) == size,
                f"{name}: stale Bedrock geometry name or texture dimensions")
        require(png_size(assets / f"textures/item/{name}_icon.png") == (32, 32), f"{name}: invalid icon size")
        verify_inventory(assets, registry_id, f"{name}_icon")
        geometry_count = sum(len(bone.get("cubes", [])) for bone in bedrock["bones"])
        require(geometry_count > 0, f"{name}: empty geometry")
        if not sources.is_dir():
            continue
        cubes = source["elements"]
        require(len(cubes) == geometry_count, f"{name}: Bedrock geometry count differs from source")
        if registry_id in PRODUCE_IDS:
            continue  # The replacement held model is verified against its own source.
        item = read_json(assets / f"models/item/{registry_id}.json")["base"]
        if item.get("loader") == "xbgd:item_style" and has_elements(item["detailed"]):
            item = item["detailed"]
        require(item["textures"]["skin"] == f"xbgd:item/{name}_plant", f"{name}: wrong item texture")
        elements = item["elements"]
        require(len(cubes) == len(elements),
                f"{name}: model element count differs from source")
        for cube, element in zip(cubes, elements, strict=True):
            require(cube["name"] == element["name"]
                    and all(abs(a + offset - b) < 1e-5 for field in ("from", "to")
                            for a, b, offset in zip(cube[field], element[field], (8, 0, 8), strict=True)),
                    f"{name}/{cube['name']}: stale in-game mesh")
            source_rotation = [(axis, angle) for axis, angle in zip("xyz", cube.get("rotation", (0, 0, 0))) if angle]
            rotation = element.get("rotation")
            require(source_rotation == ([(rotation["axis"], rotation["angle"])] if rotation else [])
                    and (not rotation or rotation["angle"] in (-45, -22.5, 22.5, 45)
                         and rotation["origin"] == [a + b for a, b in zip(cube["origin"], (8, 0, 8), strict=True)]),
                    f"{name}/{cube['name']}: stale or unsupported item rotation")
            faces = {side: face for side, face in cube["faces"].items() if face.get("texture") is not None}
            require(faces.keys() == element["faces"].keys(), f"{name}/{cube['name']}: stale face list")
            for side, face in faces.items():
                item_face = element["faces"][side]
                require(item_face["texture"] == "#skin"
                        and all(abs(pixel * 16 / size[i % 2] - uv) < 1e-5
                                for i, (pixel, uv) in enumerate(zip(face["uv"], item_face["uv"], strict=True)))
                        and face.get("rotation", 0) == item_face.get("rotation", 0),
                        f"{name}/{cube['name']}/{side}: stale texture mapping")
    return len(plants)


def main(resources: Path) -> None:
    from verify_produce_assets import verify_produce

    produce_count = verify_produce(resources)
    probes = probe_file(Path(__file__).with_name("food_uv.py").resolve())
    require(all(value is True for value in probes.values()), f"UV regression: {probes}")
    assets = resources / "assets/xbgd"
    names = {name: registry_id for registry_id, name in read_json(resources / "xbgd-model-names.json").items()}
    geometries = sorted((assets / "geo/foods").glob("*.geo.json"))
    require(bool(geometries), "processed resources do not contain Bedrock food geometry")
    for path in geometries:
        name = path.name.removesuffix(".geo.json")
        try:
            item_name = name.removesuffix("_v2")
            verify_food(assets, path, names.get(item_name, item_name))
        except (ValueError, OSError, KeyError, TypeError) as exc:
            raise ValueError(f"{name}: {exc}") from exc
    verify_shore_assets(assets)
    verify_land(resources)
    verify_fishing_rod(assets)
    verify_parcels(assets)
    verify_food_details(resources)
    verify_aquatic(resources)
    verify_creature_data(resources)
    plants = verify_plants(resources)
    print(f"Verified {len(geometries)} foods, {plants} plants, 47 coastal models, 97 terrestrial rigs, 139 aquatic models and spawn eggs, four fish shadows, "
          f"12 parcel models, {produce_count} produce items, and {len(probes)} UV probes.")


if __name__ == "__main__":
    main(Path(sys.argv[1]))
