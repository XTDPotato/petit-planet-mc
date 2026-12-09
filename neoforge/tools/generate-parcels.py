from pathlib import Path
import json
from PIL import Image, ImageDraw

root = Path(__file__).resolve().parents[1] / "src/main/resources/assets/xbgd"
for kind, icon in (("food", "mushroom_soup"), ("tool", "sea_tongs")):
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


# Body, edge, lid and recess tones sampled from the three PhotoAlbum pairs.
palettes = {
    "crab": ("#d95f17", "#f78a34", "#b44920", "#fbd4a7", "#b08262"),
    "land": ("#39501f", "#659357", "#192e1a", "#ffd1b1", "#8b675c"),
    "aquatic": ("#5f536a", "#6e68a1", "#292740", "#f9c9b2", "#91696e"),
}


def emblem(kind):
    mask = Image.new("L", (48, 32))
    pen = ImageDraw.Draw(mask)
    if kind == "crab":
        pen.ellipse((12, 12, 35, 26), fill=255)
        for flip in (False, True):
            def stroke(points, width):
                pen.line([(47-x if flip else x, y) for x, y in points], fill=255, width=width)
            stroke([(18, 14), (17, 8)], 2)
            x = 30 if flip else 17
            pen.ellipse((x-2, 6, x+1, 9), fill=255)
            stroke([(14, 18), (8, 14), (5, 11)], 3)
            stroke([(4, 6), (5, 11), (8, 12), (10, 9), (10, 5)], 3)
            for y in (19, 23, 27):
                stroke([(14, y-3), (10, y-2), (7, y+1)], 2)
    elif kind == "land":
        pen.ellipse((21, 3, 26, 8), fill=255)
        pen.polygon([(22, 9), (25, 9), (26, 19), (24, 30), (22, 27)], fill=255)
        for flip in (False, True):
            for wing in ([(21, 13), (14, 6), (7, 4), (3, 6), (4, 10), (10, 14), (20, 16)],
                         [(20, 17), (12, 17), (6, 20), (5, 24), (9, 26), (16, 23)]):
                pen.polygon([(47-x if flip else x, y) for x, y in wing], fill=255)
    else:
        pen.ellipse((3, 7, 33, 26), fill=255)
        pen.polygon([(28, 16), (41, 7), (44, 8), (43, 25), (40, 26)], fill=255)
        pen.ellipse((9, 14, 12, 17), fill=0)
        pen.arc((10, 9, 21, 23), -62, 63, fill=0, width=2)
        pen.line([(37, 16), (41, 13)], fill=0)
        pen.line([(37, 18), (41, 20)], fill=0)
    return mask


def creature_box(kind, palette):
    body, edging, shadow, cream, seam = palette
    tex = Image.new("RGB", (128, 64), body)
    pen = ImageDraw.Draw(tex)
    # A restrained vertical change in value leaves the large plastic panels smooth.
    rgb = tex.getpixel((0, 0))
    for y in range(32):
        value = 1.04 - 0.16 * (y / 31) ** 2
        pen.line((0, y, 127, y), fill=tuple(round(c * value) for c in rgb))
    badge = emblem(kind).resize((34, 24), Image.Resampling.NEAREST)
    tex.paste(cream, (15, 5, 49, 29), badge)
    colors = [body, edging, shadow, cream, seam]
    for i, color in enumerate(colors):
        pen.rectangle((i*20, 36, i*20+15, 59), fill=color)
    tex.save(root / "textures/item" / f"parcel_{kind}.png")
    parts = []

    def box(x, y, z, X, Y, Z, tone, panels=False):
        faces = {}
        for face in ("up", "down", "north", "south", "east", "west"):
            rect = [20*tone+2, 38, 20*tone+13, 57]
            if panels:
                rect = [0, 0, 64, 32] if face in ("north", "south") else [64, 0, 110, 32]
            faces[face] = {"uv": [a/8 if j % 2 == 0 else a/4 for j, a in enumerate(rect)], "texture": "#skin"}
        parts.append({"from": [x,y,z], "to": [X,Y,Z], "faces": faces})

    # The short end caps stop shy of the long faces, softening all four corners.
    def layer(x, y, z, X, Y, Z, tone, inset=.25, panels=False):
        box(x+inset,y,z,X-inset,Y,Z,tone,panels)
        box(x,y,z+inset,x+inset,Y,Z-inset,tone)
        box(X-inset,y,z+inset,X,Y,Z-inset,tone)

    layer(1.8,0,3.4,14.2,.46,12.6,2)
    layer(1.55,.46,3.2,14.45,1.12,12.8,0)
    layer(1.3,1.12,3,14.7,6.95,13,0,panels=True)
    layer(.98,6.95,2.68,15.02,7.34,13.32,3)
    layer(.94,7.34,2.64,15.06,7.53,13.36,4)
    layer(.86,7.53,2.56,15.14,7.94,13.44,3)
    layer(.82,7.94,2.52,15.18,8.43,13.48,1,.40)
    layer(1.35,8.43,3.05,14.65,8.60,12.95,3,.40)
    for z in (2.42, 12.83):
        box(7.05,7.10,z,8.95,8.52,z+.75,3)
        box(7.31,6.71,z+.06,8.69,7.10,z+.68,4)
    layer(3.65,8.60,4.90,12.35,8.84,11.10,4)
    layer(3.72,8.84,4.97,12.28,9.04,11.03,2)
    # Raised lattice with a recessed floor visible through each of the 15 openings.
    for i in range(6):
        x = round(3.72+i*1.58,2)
        box(x,9.04,4.97,round(x+.66,2),9.42,11.03,3)
    for i in range(3+1):
        z = round(4.97+i*1.8,2)
        for col in range(5):
            x = round(4.38+col*1.58,2)
            box(x,9.04,z,round(x+.92,2),9.42,round(z+.66,2),3)
    texture = f"xbgd:item/parcel_{kind}"
    (root / "models/item" / f"parcel_{kind}.json").write_text(json.dumps({
        "textures": {"skin": texture, "particle": texture}, "elements": parts
    }, separators=(",", ":")), encoding="utf-8")


for kind, palette in palettes.items():
    creature_box(kind, palette)
