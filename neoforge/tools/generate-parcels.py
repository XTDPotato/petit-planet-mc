from pathlib import Path
import json
from PIL import Image, ImageDraw

root = Path(__file__).resolve().parents[1] / "src/main/resources/assets/xbgd"
for kind, icon in (("crab", "shore_crab_specimen"), ("food", "mushroom_soup"), ("tool", "sea_tongs")):
    tex = Image.new("RGBA", (64, 64), (0, 0, 0, 255))
    d = ImageDraw.Draw(tex)
    # Palette sampled from the supplied blue lid and warm brown container.
    brown, blue, trim = (143, 119, 94), (139, 185, 218), (166, 141, 112)
    if kind == "food":
        blue = (158, 194, 146)
    if kind == "tool":
        blue = (217, 185, 112)
    d.rectangle((0, 0, 31, 23), fill=brown)
    d.rectangle((0, 20, 31, 23), fill=(124, 101, 82))
    d.rectangle((32, 0, 63, 23), fill=brown)
    d.rectangle((32, 20, 63, 23), fill=(124, 101, 82))
    source = Image.open(root / "textures/item" / f"{icon}_icon.png").convert("RGBA")
    silhouette = source.getchannel("A").getbbox()
    if silhouette:
        mask = source.getchannel("A").crop(silhouette)
        mask.thumbnail((21, 16), Image.Resampling.NEAREST)
        tint = Image.new("RGBA", mask.size, blue + (255,))
        tex.paste(tint, ((32 - mask.width) // 2, 5 + (16 - mask.height) // 2), mask)
    d.rectangle((0, 24, 15, 39), fill=blue)
    d.rectangle((16, 24, 31, 39), fill=trim)
    d.rectangle((32, 24, 47, 39), fill=(111, 157, 191) if kind == "crab" else blue)
    d.rectangle((48, 24, 63, 39), fill=(99, 74, 55))
    d.rectangle((0, 40, 31, 63), fill=blue)
    d.rounded_rectangle((4, 43, 27, 60), radius=3, fill=(109, 155, 191) if kind == "crab" else trim)
    d.rounded_rectangle((6, 45, 25, 58), radius=2, fill=blue)
    if kind == "crab":
        for y in range(46, 58, 4):
            for x in range(7, 25, 5):
                d.rectangle((x, y, x + 3, y + 2), fill=(49, 89, 129))
    tex.save(root / "textures/item" / f"parcel_{kind}.png")

    def uv(rect):
        return [v / 4 for v in rect]

    def cube(start, end, default, **faces):
        return {"from": start, "to": end, "faces": {
            face: {"uv": uv(faces.get(face, default)), "texture": "#skin"}
            for face in ("north", "south", "east", "west", "up", "down")
        }}

    elements = [
        cube([2, 0, 3], [14, 6.5, 13], [32, 0, 64, 24],
             north=[0, 0, 32, 24], south=[0, 0, 32, 24], down=[48, 24, 64, 40]),
        cube([1.5, 6.5, 2.5], [14.5, 7.4, 13.5], [32, 24, 48, 40]),
        cube([1.3, 7.4, 2.3], [14.7, 8.3, 13.7], [16, 24, 32, 40], up=[0, 24, 16, 40]),
        cube([2.2, 8.3, 3.2], [13.8, 8.65, 12.8], [0, 24, 16, 40]),
        cube([4.1, 8.65, 5], [11.9, 9.05, 11], [32, 24, 48, 40], up=[0, 40, 32, 64]),
        cube([7, 5.8, 2.2], [9, 8.2, 3.1], [0, 24, 16, 40]),
        cube([7, 5.8, 12.9], [9, 8.2, 13.8], [0, 24, 16, 40]),
    ]
    (root / "models/item" / f"parcel_{kind}.json").write_text(json.dumps({
        "textures": {"skin": f"xbgd:item/parcel_{kind}", "particle": f"xbgd:item/parcel_{kind}"},
        "elements": elements
    }, indent=2), encoding="utf-8")
