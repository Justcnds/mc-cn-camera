import math
import os
import shutil
import struct
import subprocess
import wave
from pathlib import Path
from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parent.parent
RES = ROOT / "src" / "shell" / "resources" / "assets" / "cncamera"
TEX_GUI = RES / "textures" / "gui"
TEX_ITEM = RES / "textures" / "item"
TEX_ENTITY = RES / "textures" / "entity"
SOUNDS = RES / "sounds"
CN_HUB_ICONS = Path(r"E:\cursorProject\mc-cn-hub\src\shell\resources\assets\cnhub\textures\gui\icons")

for d in (TEX_GUI, TEX_ITEM, TEX_ENTITY, SOUNDS):
    d.mkdir(parents=True, exist_ok=True)


def px_rect(draw, x, y, w, h, fill, outline=None):
    draw.rectangle([x, y, x + w - 1, y + h - 1], fill=fill, outline=outline)


def make_icon():
    # Draw crisp 16x16 mirrorless camera pixel art, scale NEAREST to 64x64
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    # Subtle dark charcoal circular/rounded backdrop
    px_rect(d, 1, 1, 14, 14, (24, 27, 34, 255), (56, 62, 76, 255))
    d.point((1, 1), (0, 0, 0, 0))
    d.point((14, 1), (0, 0, 0, 0))
    d.point((1, 14), (0, 0, 0, 0))
    d.point((14, 14), (0, 0, 0, 0))
    # EVF hump + silver top plate
    px_rect(d, 5, 3, 6, 2, (195, 204, 218, 255))
    px_rect(d, 6, 3, 4, 1, (232, 238, 246, 255))
    # Orange shutter button
    px_rect(d, 3, 4, 2, 1, (245, 118, 38, 255))
    # Camera body (matte dark graphite + top silver rim)
    px_rect(d, 2, 5, 12, 8, (36, 40, 49, 255), (18, 20, 26, 255))
    px_rect(d, 3, 5, 10, 1, (176, 185, 200, 255))
    # Grip accent
    px_rect(d, 2, 6, 2, 6, (26, 29, 36, 255))
    # Red recording LED
    d.point((12, 6), (242, 68, 68, 255))
    # Lens ring (silver/orange mirrorless mount)
    px_rect(d, 5, 6, 6, 6, (18, 22, 30, 255), (235, 124, 42, 255))
    # Glass elements + cyan/purple multi-coating glint
    px_rect(d, 6, 7, 4, 4, (22, 42, 72, 255))
    px_rect(d, 7, 8, 2, 2, (12, 22, 44, 255))
    d.point((6, 7), (128, 224, 255, 255))
    d.point((7, 7), (78, 172, 232, 255))
    d.point((9, 10), (168, 114, 245, 255))

    icon64 = img.resize((64, 64), Image.NEAREST)
    out = RES / "icon.png"
    icon64.save(out)
    if CN_HUB_ICONS.exists():
        shutil.copy2(out, CN_HUB_ICONS / "cncamera.png")
    print(f"Generated {out} ({icon64.size})")


def make_ui_atlas():
    # 256x256 pixel-art mirrorless UI atlas (all NEAREST crisp borders)
    img = Image.new("RGBA", (256, 256), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)

    # 1. Main dark camera body panel 9-slice at (0,0) 48x48
    px_rect(d, 0, 0, 48, 48, (22, 25, 31, 242), (76, 84, 98, 255))
    px_rect(d, 1, 1, 46, 46, (22, 25, 31, 242), (38, 43, 52, 255))
    px_rect(d, 2, 2, 44, 2, (46, 52, 64, 255))

    # 2. Translucent viewfinder dial panel 9-slice at (48,0) 48x48
    px_rect(d, 48, 0, 48, 48, (14, 16, 21, 212), (235, 128, 48, 220))
    px_rect(d, 49, 1, 46, 46, (14, 16, 21, 212), (48, 54, 66, 200))

    # 3. Gallery / sub-card panel 9-slice at (96,0) 48x48
    px_rect(d, 96, 0, 48, 48, (30, 34, 42, 245), (96, 106, 124, 255))
    px_rect(d, 97, 1, 46, 46, (30, 34, 42, 245), (42, 47, 58, 255))

    # 4. Button states (each 64x20): normal, hover, pressed, accent-orange, accent-green, accent-red
    btns = [
        (0, 56, (44, 49, 60, 255), (84, 93, 110, 255), (62, 68, 82, 255)),
        (64, 56, (58, 66, 80, 255), (242, 138, 56, 255), (84, 94, 112, 255)),
        (128, 56, (28, 32, 40, 255), (210, 112, 40, 255), (20, 24, 30, 255)),
        (0, 80, (214, 98, 28, 255), (255, 166, 92, 255), (238, 124, 48, 255)),
        (64, 80, (36, 148, 92, 255), (92, 224, 152, 255), (50, 174, 112, 255)),
        (128, 80, (176, 46, 52, 255), (242, 108, 112, 255), (202, 62, 68, 255)),
    ]
    for bx, by, fill, border, hi in btns:
        px_rect(d, bx, by, 64, 20, fill, border)
        px_rect(d, bx + 1, by + 1, 62, 2, hi)
        px_rect(d, bx + 1, by + 18, 62, 1, (16, 18, 24, 200))

    # 5. Checkbox unchecked (0,108) & checked (16,108) 14x14
    px_rect(d, 0, 108, 14, 14, (24, 28, 36, 255), (104, 114, 132, 255))
    px_rect(d, 16, 108, 14, 14, (36, 142, 90, 255), (120, 236, 172, 255))
    # Checkmark pixels
    for cx, cy in [(19, 115), (20, 116), (21, 117), (22, 116), (23, 115), (24, 114), (25, 113), (26, 112)]:
        px_rect(d, cx, cy, 2, 2, (255, 255, 255, 255))

    # 6. Slider track (36,112) 64x6 and thumb (104,108) 8x14
    px_rect(d, 36, 112, 64, 6, (18, 20, 26, 255), (78, 86, 102, 255))
    px_rect(d, 104, 108, 8, 14, (238, 128, 46, 255), (255, 208, 152, 255))
    px_rect(d, 106, 111, 4, 8, (255, 178, 108, 255))

    # 7. Small 16x16 badge icons at row y=132: flash, timer, selfie, gallery, sd, tripod, print, export
    # Flash (0,132)
    for x, y in [(8,133),(7,134),(6,135),(5,136),(6,136),(7,136),(8,136),(9,136),(8,137),(7,138),(6,139),(5,140)]:
        px_rect(d, x, y, 2, 2, (255, 224, 92, 255))
    # Timer (16,132)
    px_rect(d, 20, 135, 8, 8, (40, 48, 62, 255), (210, 220, 236, 255))
    px_rect(d, 22, 133, 4, 2, (240, 140, 56, 255))
    px_rect(d, 23, 137, 2, 3, (255, 255, 255, 255))
    px_rect(d, 24, 139, 3, 1, (255, 160, 80, 255))
    # Selfie (32,132)
    px_rect(d, 37, 134, 6, 5, (236, 198, 164, 255))
    px_rect(d, 35, 140, 10, 5, (92, 172, 242, 255))
    px_rect(d, 44, 136, 3, 4, (238, 126, 46, 255))

    out = TEX_GUI / "ui_atlas.png"
    img.save(out)
    print(f"Generated {out} ({img.size})")


def make_item_and_entity_textures():
    # 1. camera_body_3d.png (16x16)
    body = Image.new("RGBA", (16, 16), (34, 38, 46, 255))
    d = ImageDraw.Draw(body)
    px_rect(d, 0, 0, 16, 3, (176, 186, 202, 255))
    px_rect(d, 0, 3, 16, 1, (108, 116, 132, 255))
    px_rect(d, 0, 4, 16, 7, (34, 38, 46, 255))
    # Leather texture dots
    for y in range(4, 11, 2):
        for x in range(1, 15, 2):
            d.point((x, y), (26, 29, 36, 255))
    # LCD screen area & red indicator
    px_rect(d, 2, 5, 9, 5, (18, 24, 32, 255), (68, 76, 90, 255))
    d.point((13, 5), (242, 62, 62, 255))
    px_rect(d, 0, 11, 16, 5, (44, 49, 58, 255))
    body.save(TEX_ITEM / "camera_body_3d.png")

    # 2. camera_lens_3d.png (16x16)
    lens = Image.new("RGBA", (16, 16), (24, 27, 34, 255))
    d = ImageDraw.Draw(lens)
    px_rect(d, 0, 0, 16, 16, (28, 32, 40, 255), (235, 124, 42, 255))
    px_rect(d, 2, 2, 12, 12, (16, 22, 34, 255), (72, 82, 98, 255))
    px_rect(d, 4, 4, 8, 8, (18, 44, 78, 255))
    px_rect(d, 6, 6, 4, 4, (10, 18, 34, 255))
    px_rect(d, 4, 4, 2, 2, (124, 224, 255, 255))
    px_rect(d, 10, 10, 2, 2, (168, 112, 245, 255))
    lens.save(TEX_ITEM / "camera_lens_3d.png")

    # 3. sd_card.png (16x16)
    sd = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    d = ImageDraw.Draw(sd)
    px_rect(d, 3, 2, 10, 12, (34, 40, 52, 255), (18, 20, 28, 255))
    d.point((12, 2), (0, 0, 0, 0))
    d.point((12, 3), (0, 0, 0, 0))
    d.point((11, 2), (0, 0, 0, 0))
    px_rect(d, 4, 5, 8, 6, (236, 124, 42, 255))
    px_rect(d, 5, 6, 6, 2, (255, 244, 228, 255))
    px_rect(d, 4, 12, 8, 1, (226, 192, 72, 255))
    sd.save(TEX_ITEM / "sd_card.png")

    # 4. photograph.png (16x16)
    ph = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    d = ImageDraw.Draw(ph)
    px_rect(d, 2, 2, 12, 12, (242, 240, 234, 255), (140, 138, 132, 255))
    px_rect(d, 3, 3, 10, 8, (76, 148, 224, 255))
    px_rect(d, 3, 8, 10, 3, (68, 152, 78, 255))
    px_rect(d, 9, 4, 2, 2, (255, 228, 122, 255))
    ph.save(TEX_ITEM / "photograph.png")

    # 5. photo_album.png (16x16)
    al = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    d = ImageDraw.Draw(al)
    px_rect(d, 2, 2, 12, 13, (124, 64, 42, 255), (68, 32, 20, 255))
    px_rect(d, 2, 2, 3, 13, (94, 46, 30, 255))
    px_rect(d, 6, 4, 6, 5, (240, 232, 212, 255), (212, 174, 72, 255))
    px_rect(d, 7, 5, 4, 3, (74, 144, 212, 255))
    px_rect(d, 6, 11, 6, 1, (222, 184, 82, 255))
    al.save(TEX_ITEM / "photo_album.png")

    # 6. tripod.png (16x16 item icon)
    tr = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    d = ImageDraw.Draw(tr)
    px_rect(d, 5, 2, 6, 2, (62, 68, 80, 255), (28, 32, 38, 255))
    px_rect(d, 7, 4, 2, 4, (132, 142, 158, 255))
    d.line([(7, 7), (3, 14)], fill=(48, 54, 64, 255), width=1)
    d.line([(8, 7), (12, 14)], fill=(48, 54, 64, 255), width=1)
    d.line([(7, 7), (7, 14)], fill=(86, 94, 108, 255), width=1)
    d.point((3, 14), (236, 126, 46, 255))
    d.point((12, 14), (236, 126, 46, 255))
    d.point((7, 14), (236, 126, 46, 255))
    tr.save(TEX_ITEM / "tripod.png")

    # 7. photo_frame.png (16x16 item icon)
    fr = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    d = ImageDraw.Draw(fr)
    px_rect(d, 1, 2, 14, 12, (146, 98, 56, 255), (84, 52, 28, 255))
    px_rect(d, 3, 4, 10, 8, (232, 228, 218, 255), (108, 72, 40, 255))
    px_rect(d, 4, 5, 8, 6, (92, 162, 224, 255))
    px_rect(d, 4, 9, 8, 2, (74, 148, 76, 255))
    fr.save(TEX_ITEM / "photo_frame.png")

    # Entity textures
    for name, c1, c2 in [
        ("photo_frame_wood.png", (142, 96, 54, 255), (92, 58, 30, 255)),
        ("photo_frame_dark.png", (38, 42, 50, 255), (18, 20, 26, 255)),
        ("photo_frame_gold.png", (212, 174, 72, 255), (138, 104, 34, 255)),
        ("tripod.png", (48, 54, 66, 255), (28, 32, 40, 255)),
    ]:
        t = Image.new("RGBA", (16, 16), c1)
        td = ImageDraw.Draw(t)
        px_rect(td, 0, 0, 16, 16, c1, c2)
        for i in range(2, 14, 3):
            td.line([(1, i), (14, i)], fill=c2)
        t.save(TEX_ENTITY / name)

    # Empty frame placeholder photo
    ph_ent = Image.new("RGBA", (64, 64), (26, 30, 38, 255))
    pd = ImageDraw.Draw(ph_ent)
    px_rect(pd, 2, 2, 60, 60, (30, 35, 44, 255), (78, 88, 104, 255))
    px_rect(pd, 20, 22, 24, 18, (46, 52, 66, 255), (156, 168, 188, 255))
    px_rect(pd, 28, 26, 8, 10, (24, 34, 48, 255), (235, 128, 46, 255))
    ph_ent.save(TEX_ENTITY / "placeholder_photo.png")
    print("Generated all item and entity textures.")


def write_ogg_from_samples(samples, sr, ogg_path):
    wav_path = ogg_path.with_suffix(".wav")
    with wave.open(str(wav_path), "wb") as wf:
        wf.setnchannels(1)
        wf.setsampwidth(2)
        wf.setframerate(sr)
        frames = bytearray()
        for s in samples:
            v = max(-1.0, min(1.0, s))
            frames.extend(struct.pack("<h", int(v * 32767)))
        wf.writeframes(bytes(frames))
    subprocess.run(
        ["ffmpeg", "-y", "-loglevel", "error", "-i", str(wav_path), "-c:a", "libvorbis", "-q:a", "4", str(ogg_path)],
        check=True,
    )
    wav_path.unlink(missing_ok=True)


def make_sounds():
    sr = 44100
    # 1. Crisp DSLR/mirrorless two-curtain mechanical shutter click (0.14s)
    n = int(sr * 0.14)
    shutter = []
    for i in range(n):
        t = i / sr
        # Deterministic pseudo-noise for mechanical snap
        noise = math.sin(i * 12.9898) * 43758.5453
        noise = (noise - math.floor(noise)) * 2.0 - 1.0
        # Curtain 1 at t=0.004, Curtain 2 at t=0.052
        env1 = math.exp(-((t - 0.004) ** 2) / (2 * 0.0035 ** 2))
        env2 = math.exp(-((t - 0.052) ** 2) / (2 * 0.0055 ** 2))
        click1 = (0.65 * noise + 0.35 * math.sin(2 * math.pi * 1650 * t)) * env1
        click2 = (0.55 * noise + 0.45 * math.sin(2 * math.pi * 1180 * t)) * env2 * 0.8
        shutter.append(0.85 * (click1 + click2))
    write_ogg_from_samples(shutter, sr, SOUNDS / "shutter_click.ogg")

    # 2. Autofocus double beep (0.16s)
    n = int(sr * 0.16)
    af = []
    for i in range(n):
        t = i / sr
        e = 0.0
        if 0.005 <= t <= 0.055:
            e = math.sin(math.pi * (t - 0.005) / 0.05)
        elif 0.08 <= t <= 0.13:
            e = math.sin(math.pi * (t - 0.08) / 0.05)
        af.append(0.32 * e * math.sin(2 * math.pi * 2680 * t))
    write_ogg_from_samples(af, sr, SOUNDS / "focus_beep.ogg")

    # 3. Timer tick (0.08s)
    n = int(sr * 0.08)
    tick = [0.35 * math.exp(-i / (sr * 0.015)) * math.sin(2 * math.pi * 1920 * (i / sr)) for i in range(n)]
    write_ogg_from_samples(tick, sr, SOUNDS / "timer_tick.ogg")

    # 4. Flash pop (0.12s)
    n = int(sr * 0.12)
    flash = []
    for i in range(n):
        t = i / sr
        noise = math.sin(i * 78.233) * 19341.123
        noise = (noise - math.floor(noise)) * 2.0 - 1.0
        e = math.exp(-t / 0.022)
        flash.append(0.6 * e * (0.7 * noise + 0.3 * math.sin(2 * math.pi * 420 * t)))
    write_ogg_from_samples(flash, sr, SOUNDS / "flash_pop.ogg")
    print("Generated 4 mechanical camera OGG sounds.")


if __name__ == "__main__":
    make_icon()
    make_ui_atlas()
    make_item_and_entity_textures()
    make_sounds()
