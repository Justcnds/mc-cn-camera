import json
import math
from pathlib import Path
from PIL import Image, ImageDraw

ROOT = Path(r"E:\cursorProject\mc-cn-camera\src\shell\resources\assets\cncamera")
TEX_DIR = ROOT / "textures" / "item"
MOD_DIR = ROOT / "models" / "item"


def build_textures():
    # 1. Crisp 32x32 camera_body_3d.png
    # UV layout (in 0..16 Minecraft model UV units):
    #   [0..8, 0..8]   -> Fine dark pebble leatherette
    #   [8..16, 0..8]  -> Rear articulating glossy LCD screen with green AF reticle
    #   [0..16, 8..12] -> Brushed titanium/magnesium metallic top deck
    #   [0..16, 12..16]-> Ribbed rubber grip & knurled lens barrel texture
    body = Image.new("RGBA", (32, 32), (34, 37, 44, 255))
    px = body.load()
    for y in range(32):
        for x in range(32):
            if y < 16:
                grain = ((x * 13 + y * 29) ^ (x * 7)) % 9 - 4
                px[x, y] = (
                    max(20, min(54, 33 + grain)),
                    max(22, min(58, 36 + grain)),
                    max(26, min(64, 43 + grain)),
                    255,
                )
            elif y < 24:
                streak = ((x * 5 + y * 3) % 7) - 3
                px[x, y] = (74 + streak, 79 + streak, 89 + streak, 255)
            else:
                rib = 7 if (x % 2 == 0) else -5
                px[x, y] = (28 + rib, 31 + rib, 38 + rib, 255)

    d = ImageDraw.Draw(body)
    # Rear LCD screen panel (x=17..30, y=1..14)
    d.rectangle([17, 1, 30, 14], fill=(15, 17, 22, 255), outline=(66, 72, 84, 255))
    d.rectangle([19, 3, 28, 12], fill=(20, 34, 52, 255))
    d.line([(20, 4), (24, 4)], fill=(64, 102, 144, 255))
    d.line([(20, 5), (22, 5)], fill=(48, 82, 120, 255))
    # Tiny green AF focus reticle on rear LCD
    d.point([(23, 7), (24, 7), (23, 8), (24, 8)], fill=(76, 232, 146, 255))
    # Subtle metallic chamfer line on top plate
    d.line([(0, 16), (31, 16)], fill=(138, 144, 156, 255))
    body.save(TEX_DIR / "camera_body_3d.png")

    # 2. Crisp 32x32 camera_lens_3d.png
    lens = Image.new("RGBA", (32, 32), (24, 27, 33, 255))
    lpx = lens.load()
    cx, cy = 15.5, 15.5
    for y in range(32):
        for x in range(32):
            dx, dy = x - cx, y - cy
            dist = math.hypot(dx, dy)
            ang = math.atan2(dy, dx)
            if dist > 14.8:
                lpx[x, y] = (28, 31, 38, 255)
            elif dist > 13.0:
                s = int(10 * math.cos(ang * 2))
                lpx[x, y] = (44 + s, 48 + s, 56 + s, 255)
            elif dist > 11.4:
                s = int(18 * math.cos(ang - 0.8))
                lpx[x, y] = (min(255, 232 + s), min(255, 146 + s // 2), max(20, 40 + s // 3), 255)
            elif dist > 9.8:
                lpx[x, y] = (18, 21, 27, 255)
            elif dist > 3.6:
                t = (dist - 3.6) / 6.2
                coat = 0.5 + 0.5 * math.sin(ang * 2.0 + t * 3.5)
                r = int(14 + 34 * coat * (1.0 - t * 0.4))
                g = int(28 + 64 * (1.0 - coat) * (0.4 + 0.6 * t))
                b = int(60 + 98 * (0.35 + 0.65 * coat))
                lpx[x, y] = (min(255, r), min(255, g), min(255, b), 255)
            else:
                lpx[x, y] = (8, 12, 20, 255)

    ld = ImageDraw.Draw(lens)
    ld.rectangle([10, 9, 12, 11], fill=(200, 244, 255, 255))
    ld.point([(13, 9), (10, 12)], fill=(125, 210, 248, 255))
    ld.rectangle([19, 20, 20, 21], fill=(180, 118, 240, 255))
    # Corner accent swatches (outside circular glass, used by metallic dials/hotshoe/REC/ring)
    ld.rectangle([0, 0, 3, 3], fill=(236, 148, 40, 255))     # Orange-gold swatch [0..2, 0..2]
    ld.rectangle([28, 0, 31, 3], fill=(208, 214, 224, 255))  # Brushed silver swatch [14..16, 0..2]
    ld.rectangle([0, 28, 3, 31], fill=(228, 52, 52, 255))    # Crimson REC swatch [0..2, 14..16]
    ld.rectangle([28, 28, 31, 31], fill=(56, 61, 70, 255))   # Dark metallic dial swatch [14..16, 14..16]
    lens.save(TEX_DIR / "camera_lens_3d.png")


def solid_box(name, frm, to, tex, uv, rot=None):
    elem = {
        "name": name,
        "from": frm,
        "to": to,
        "faces": {
            f: {"uv": uv, "texture": tex}
            for f in ("north", "south", "east", "west", "up", "down")
        },
    }
    if rot:
        elem["rotation"] = rot
    return elem


def oct_ring(prefix, cx, cy, z0, z1, radius, tex, side_uv, front_uv=None):
    """Creates a sleek 8-sided cylindrical lens ring using two Z-rotated intersecting boxes (0° & 45°)."""
    # For an octagon inscribed cleanly, half-width = r * 0.924
    r = round(radius * 0.924, 3)
    h = round(radius * 0.383, 3)  # octagon side half-width -> 4 boxes or 2 square boxes at 0 & 45 deg
    # 2 square boxes of half-side r*0.86 rotated 0° and 45° around Z form an awesome compact 8-sided barrel!
    s = round(radius * 0.85, 3)
    e0 = solid_box(f"{prefix}_a", [cx - s, cy - s, z0], [cx + s, cy + s, z1], tex, side_uv)
    e1 = solid_box(
        f"{prefix}_b",
        [cx - s, cy - s, z0],
        [cx + s, cy + s, z1],
        tex,
        side_uv,
        rot={"origin": [cx, cy, (z0 + z1) * 0.5], "axis": "z", "angle": 45},
    )
    if front_uv:
        e0["faces"]["north"] = {"uv": front_uv, "texture": "#lens"}
        e1["faces"]["north"] = {"uv": front_uv, "texture": "#lens"}
    return [e0, e1]


def build_model():
    UV_LEATHER = [0, 0, 8, 8]
    UV_LCD = [8.5, 0.5, 15.5, 7.5]
    UV_METAL = [0, 8, 16, 12]
    UV_RIB = [0, 12, 16, 16]
    UV_ORANGE = [0.2, 0.2, 1.8, 1.8]
    UV_SILVER = [14.2, 0.2, 15.8, 1.8]
    UV_RED = [0.2, 14.2, 1.8, 15.8]
    UV_DIAL = [14.2, 14.2, 15.8, 15.8]
    UV_GLASS = [2.5, 2.5, 13.5, 13.5]

    elements = []

    # 1. Main Camera Chassis (Leatherette body + Brushed Magnesium Top & Bottom Plates)
    body = solid_box("chassis_leather", [3.4, 4.6, 6.8], [12.6, 9.6, 10.6], "#body", UV_LEATHER)
    body["faces"]["south"] = {"uv": UV_LCD, "texture": "#body"}  # Rear LCD panel!
    elements.append(body)
    elements.append(solid_box("top_deck", [3.4, 9.6, 6.8], [12.6, 10.5, 10.6], "#body", UV_METAL))
    elements.append(solid_box("bottom_plate", [3.4, 4.2, 6.8], [12.6, 4.6, 10.6], "#body", UV_METAL))

    # 2. Ergonomic Sculpted Right-Hand Grip + Slanted Shutter Deck + Front Dial + Shutter Button
    elements.append(solid_box("grip_main", [2.6, 4.2, 5.6], [4.9, 9.6, 7.2], "#body", UV_RIB))
    elements.append(solid_box("grip_outer_bevel", [2.3, 4.5, 6.1], [2.7, 9.3, 7.6], "#body", UV_RIB))
    elements.append(
        solid_box(
            "shutter_slope",
            [2.8, 9.2, 5.7],
            [4.8, 10.3, 7.2],
            "#body",
            UV_METAL,
            rot={"origin": [3.8, 9.6, 6.6], "axis": "x", "angle": 22.5},
        )
    )
    elements.append(solid_box("shutter_collar", [3.3, 10.15, 6.0], [4.3, 10.45, 7.0], "#lens", UV_SILVER))
    elements.append(solid_box("shutter_btn", [3.48, 10.45, 6.18], [4.12, 10.72, 6.82], "#lens", UV_ORANGE))
    elements.append(solid_box("rec_btn", [4.6, 10.48, 7.9], [5.15, 10.72, 8.45], "#lens", UV_RED))
    elements.append(solid_box("front_cmd_dial", [3.2, 8.7, 5.42], [4.4, 9.2, 5.85], "#lens", UV_DIAL))

    # 3. Sculpted 2-Tier EVF Pentaprism Hump + Hot Shoe + Rear Rubber Eyecup
    elements.append(solid_box("evf_base", [5.7, 10.5, 7.0], [10.3, 11.4, 10.7], "#body", UV_METAL))
    elements.append(solid_box("evf_crown", [6.3, 11.4, 7.3], [9.7, 12.15, 10.6], "#body", UV_METAL))
    elements.append(solid_box("hot_shoe", [7.1, 12.15, 7.8], [8.9, 12.42, 9.6], "#lens", UV_SILVER))
    elements.append(solid_box("eyecup_rubber", [6.8, 10.6, 10.6], [9.2, 11.9, 11.15], "#body", UV_RIB))

    # 4. Top Twin Knurled Control Dials (Mode Dial + EV Dial) + Side Strap Lugs
    elements.append(solid_box("mode_dial_a", [10.6, 10.5, 7.6], [12.1, 11.15, 9.1], "#lens", UV_DIAL))
    elements.append(
        solid_box(
            "mode_dial_b",
            [10.6, 10.5, 7.6],
            [12.1, 11.15, 9.1],
            "#lens",
            UV_DIAL,
            rot={"origin": [11.35, 10.8, 8.35], "axis": "y", "angle": 45},
        )
    )
    elements.append(solid_box("ev_dial", [4.5, 10.5, 8.8], [5.5, 10.95, 9.8], "#lens", UV_DIAL))
    elements.append(solid_box("lug_left", [12.6, 8.6, 8.3], [13.05, 9.3, 9.0], "#lens", UV_SILVER))
    elements.append(solid_box("lug_right", [2.95, 8.6, 8.3], [3.4, 9.3, 9.0], "#lens", UV_SILVER))

    # 5. Rear Articulating LCD Frame + Thumb Grip
    elements.append(solid_box("rear_lcd_bezel", [4.6, 4.8, 10.55], [11.8, 9.3, 10.85], "#body", UV_METAL))
    lcd_glass = solid_box("rear_lcd_glass", [4.9, 5.1, 10.82], [11.5, 9.0, 10.92], "#body", UV_LCD)
    elements.append(lcd_glass)

    # 6. Octagonal Pro S-Line / G-Master Multi-Stage Lens (cx=8.1, cy=7.35, extending along -Z = north!)
    lcx, lcy = 8.1, 7.35
    # Brushed Silver Bayonet Mount Flange + Signature Anodized Orange-Gold Ring
    elements.extend(oct_ring("mount_flange", lcx, lcy, 6.25, 6.85, 2.55, "#lens", UV_SILVER))
    elements.extend(oct_ring("orange_ring", lcx, lcy, 5.85, 6.28, 2.48, "#lens", UV_ORANGE))
    # Rear Barrel + Ribbed Rubber Zoom Ring + Sleek Front Focus Barrel
    elements.extend(oct_ring("lens_rear", lcx, lcy, 4.35, 5.88, 2.38, "#body", UV_METAL))
    elements.extend(oct_ring("lens_zoom_rib", lcx, lcy, 2.65, 4.38, 2.48, "#body", UV_RIB))
    elements.extend(oct_ring("lens_front", lcx, lcy, 1.55, 2.68, 2.28, "#body", UV_METAL, front_uv=UV_GLASS))
    # Deep Recessed Multi-Coated Sapphire Front Glass Element
    elements.append(solid_box("lens_glass_disc", [lcx - 1.55, lcy - 1.55, 1.48], [lcx + 1.55, lcy + 1.55, 1.62], "#lens", UV_GLASS))

    # 7. Sculpted 4-Petal Tulip Lens Hood (Top & Bottom long petals, Left & Right shorter petals!)
    elements.append(solid_box("hood_top", [lcx - 1.65, lcy + 1.95, 0.35], [lcx + 1.65, lcy + 2.30, 1.62], "#body", UV_RIB))
    elements.append(solid_box("hood_bot", [lcx - 1.65, lcy - 2.30, 0.35], [lcx + 1.65, lcy - 1.95, 1.62], "#body", UV_RIB))
    elements.append(solid_box("hood_left", [lcx + 1.95, lcy - 1.35, 0.85], [lcx + 2.30, lcy + 1.35, 1.62], "#body", UV_RIB))
    elements.append(solid_box("hood_right", [lcx - 2.30, lcy - 1.35, 0.85], [lcx - 1.95, lcy + 1.35, 1.62], "#body", UV_RIB))

    model = {
        "credit": "CN Camera Flagship 3D Mirrorless Model",
        "textures": {
            "body": "cncamera:item/camera_body_3d",
            "lens": "cncamera:item/camera_lens_3d",
            "particle": "cncamera:item/camera_body_3d",
        },
        "elements": elements,
        "display": {
            "thirdperson_righthand": {
                "rotation": [10, 0, 0],
                "translation": [0, 1.5, -1.0],
                "scale": [0.78, 0.78, 0.78],
            },
            "thirdperson_lefthand": {
                "rotation": [10, 0, 0],
                "translation": [0, 1.5, -1.0],
                "scale": [0.78, 0.78, 0.78],
            },
            "firstperson_righthand": {
                "rotation": [5, -16, 0],
                "translation": [1.0, 2.0, -0.8],
                "scale": [0.72, 0.72, 0.72],
            },
            "firstperson_lefthand": {
                "rotation": [5, 16, 0],
                "translation": [1.0, 2.0, -0.8],
                "scale": [0.72, 0.72, 0.72],
            },
            "gui": {
                "rotation": [24, 142, 0],
                "translation": [0.2, 0.5, 0],
                "scale": [1.18, 1.18, 1.18],
            },
            "ground": {
                "translation": [0, 2.2, 0],
                "scale": [0.62, 0.62, 0.62],
            },
            "fixed": {
                "rotation": [0, 180, 0],
                "scale": [1.08, 1.08, 1.08],
            },
        },
    }
    (MOD_DIR / "mirrorless_camera.json").write_text(json.dumps(model, indent=2), encoding="utf-8")
    print(f"Wrote sculpted {len(elements)}-element mirrorless_camera.json + 32x32 textures!")


if __name__ == "__main__":
    build_textures()
    build_model()
