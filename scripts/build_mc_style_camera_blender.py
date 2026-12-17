"""
Minecraft-Stylized Flagship Mirrorless Camera Generator (Blender 4.2 + Crisp Pixel-Art Atlas).
Designed to blend 100% seamlessly with Minecraft's iconic blocky / Create / JAPPA pixel-art aesthetic:
  - Crisp flat-shaded stylized blocky geometry with clean 1-step micro-chamfers & octagonal (8-sided) lens barrels
  - Zero mushy hyper-real geometry; every silhouette reads sharply at both first-person and 16x16 inventory scale
  - Explicit per-face UV mapping onto a crisp 128x128 pixel-art atlas (GL_NEAREST sharp pixels!)
  - 3 flagship palettes: 0=经典黑银, 1=复古银黑, 2=白钛限定
  - 3 telescoping OBJ parts (camera_body.obj, camera_mid.obj, camera_front.obj) for live 10mm->200mm zoom
"""

import bpy
import bmesh
import math
import os
from mathutils import Vector, Euler

OUT_DIR = r"E:\cursorProject\mc-cn-camera\src\hot\resources\cncamera_models"
BLEND_OUT = r"E:\cursorProject\mc-cn-camera\blender\flagship_camera_mc.blend"
PREVIEW_OUT = r"E:\cursorProject\mc-cn-camera\blender\preview_camera_mc.png"

os.makedirs(OUT_DIR, exist_ok=True)
os.makedirs(os.path.dirname(BLEND_OUT), exist_ok=True)

# ==============================================================================
# 4x4 TILE ATLAS LAYOUT (128x128 px, each tile = 32x32 px, crisp MC pixel art!)
# Tile (col, row) where col in 0..3, row in 0..3 (row 0 = bottom in Blender UV)
# ==============================================================================
TILES = {
    'leather':    (0, 3),
    'top_metal':  (1, 3),
    'chrome':     (2, 3),
    'accent':     (3, 3),
    'barrel':     (0, 2),
    'lens_grip':  (1, 2),
    'mid_barrel': (2, 2),
    'hood':       (3, 2),
    'glass':      (0, 1),
    'lcd_rear':   (1, 1),
    'lcd_top':    (2, 1),
    'dial':       (3, 1),
    'rubber':     (0, 0),
    'red_dot':    (1, 0),
    'brass':      (2, 0),
    'chassis':    (3, 0),
}


def tile_uv_rect(tile_name, inset=0.02):
    col, row = TILES[tile_name]
    u0 = col * 0.25 + inset * 0.25
    v0 = row * 0.25 + inset * 0.25
    u1 = (col + 1) * 0.25 - inset * 0.25
    v1 = (row + 1) * 0.25 - inset * 0.25
    return u0, v0, u1, v1


def clamp_byte(v):
    return max(0, min(255, int(round(v))))


def shade(rgb, mult):
    return (clamp_byte(rgb[0] * mult), clamp_byte(rgb[1] * mult), clamp_byte(rgb[2] * mult))


def hash2(x, y, seed=0):
    n = (x * 374761393 + y * 668265263 + seed * 1442695041) & 0xFFFFFFFF
    n = ((n ^ (n >> 13)) * 1274126177) & 0xFFFFFFFF
    return ((n ^ (n >> 16)) & 0xFF) / 255.0


def build_pixel_atlas(style_idx, out_png_path):
    """Generates a razor-sharp 128x128 Minecraft pixel-art atlas (4x4 grid of 32x32 tiles)."""
    if style_idx == 1:  # 复古银黑 (Leica / Fuji Silver Top + Deep Black Leather + Crimson)
        p = {
            'leather': (42, 45, 52),
            'chassis': (54, 58, 66),
            'top_metal': (210, 215, 224),
            'chrome': (228, 232, 240),
            'accent': (224, 56, 54),
            'barrel': (48, 52, 60),
            'mid_barrel': (96, 102, 112),
            'hood': (38, 41, 48),
            'dial': (58, 62, 70),
            'rubber': (34, 37, 43),
        }
    elif style_idx == 2:  # 白钛限定 (Pearl Titanium White + Satin Silver + Champagne Gold)
        p = {
            'leather': (218, 222, 228),
            'chassis': (202, 208, 216),
            'top_metal': (236, 240, 246),
            'chrome': (244, 246, 250),
            'accent': (230, 184, 86),
            'barrel': (216, 220, 228),
            'mid_barrel': (184, 190, 200),
            'hood': (176, 182, 192),
            'dial': (158, 164, 174),
            'rubber': (140, 146, 156),
        }
    else:  # 0: 经典黑银 (Pro Charcoal + Gunmetal Top + Sony G-Master Orange)
        p = {
            'leather': (46, 50, 58),
            'chassis': (60, 66, 76),
            'top_metal': (112, 120, 134),
            'chrome': (206, 214, 226),
            'accent': (242, 138, 36),
            'barrel': (52, 57, 66),
            'mid_barrel': (94, 102, 116),
            'hood': (40, 44, 52),
            'dial': (64, 70, 82),
            'rubber': (34, 38, 46),
        }

    W = H = 128
    # Blender Image pixels are bottom-to-top RGBA floats
    buf = [0.0] * (W * H * 4)

    def set_px(tx, ty, lx, ly, rgb):
        gx = tx * 32 + lx
        gy = ty * 32 + ly
        idx = (gy * W + gx) * 4
        buf[idx] = rgb[0] / 255.0
        buf[idx + 1] = rgb[1] / 255.0
        buf[idx + 2] = rgb[2] / 255.0
        buf[idx + 3] = 1.0

    # Helper: crisp 16x16 logical MC pixel grid (2x2 texels per logical pixel for razor-sharp MC look!)
    def fill_tile_16(name, fn):
        tx, ty = TILES[name]
        for py in range(16):
            for px in range(16):
                rgb = fn(px, py)
                for dy in (0, 1):
                    for dx in (0, 1):
                        set_px(tx, ty, px * 2 + dx, py * 2 + dy, rgb)

    # 1. Leatherette (JAPPA-style crisp 2-tone MC pixel dither + subtle 1px edge bevel)
    def px_leather(x, y):
        base = p['leather']
        border = (x == 0 or x == 15 or y == 0 or y == 15)
        if border:
            return shade(base, 0.78 if (y == 0 or x == 15) else 1.12)
        h = hash2(x, y, 11)
        if (x + y) % 2 == 0 and h > 0.45:
            return shade(base, 1.14)
        elif h < 0.28:
            return shade(base, 0.86)
        return base

    # 2. Top brushed metal (crisp horizontal MC metal streaks + bright top bevel highlight)
    def px_top_metal(x, y):
        base = p['top_metal']
        if y == 15:
            return shade(base, 1.22)
        if y == 0:
            return shade(base, 0.72)
        if x == 0 or x == 15:
            return shade(base, 0.88)
        streak = 0.94 + 0.14 * hash2(x // 2, y, 23)
        if y in (12, 13):
            streak += 0.08
        return shade(base, streak)

    # 3. Chrome / stainless steel (bright diagonal MC iron ingot sheen)
    def px_chrome(x, y):
        base = p['chrome']
        if x == 0 or y == 15:
            return shade(base, 1.15)
        if x == 15 or y == 0:
            return shade(base, 0.74)
        diag = (x + y) % 16
        if diag in (6, 7):
            return shade(base, 1.18)
        if diag in (12, 13):
            return shade(base, 0.86)
        return base

    # 4. Accent ring / shutter button (vivid anodized with bright specular band)
    def px_accent(x, y):
        base = p['accent']
        if y in (12, 13, 14):
            return shade(base, 1.24)
        if y in (0, 1):
            return shade(base, 0.68)
        return base

    # 5. Lens Barrel (satin dark metal with subtle pixel highlight & crisp white focal ticks!)
    def px_barrel(x, y):
        base = p['barrel']
        if y == 15 or y == 0:
            return shade(base, 0.72)
        if y == 12:
            return shade(base, 1.24)
        if y == 6 and x in (3, 7, 11, 14):
            return (225, 230, 238)  # crisp engraved distance tick marks!
        return shade(base, 0.96 + 0.08 * hash2(x, y, 31))

    # 6. Lens Rubber Grip Ring (crisp alternating pixel-art vertical grooves!)
    def px_lens_grip(x, y):
        base = p['rubber']
        if y == 0 or y == 15:
            return shade(base, 0.70)
        if x % 2 == 0:
            return shade(base, 1.38 if y > 9 else 1.22)
        return shade(base, 0.65)

    # 7. Mid Telescoping Barrel (metallic satin with silver highlight)
    def px_mid(x, y):
        base = p['mid_barrel']
        if y in (13, 14):
            return shade(base, 1.25)
        if y in (0, 1):
            return shade(base, 0.72)
        return shade(base, 0.95 + 0.10 * hash2(x // 2, y, 47))

    # 8. Tulip Lens Hood (matte charcoal with crisp rim highlight)
    def px_hood(x, y):
        base = p['hood']
        if y == 15:
            return shade(base, 1.30)
        if y == 0:
            return shade(base, 0.75)
        return shade(base, 0.94 + 0.10 * hash2(x, y, 59))

    # 9. Iconic MC Pixel-Art Multi-Coated Sapphire/Emerald Lens Glass!
    def px_glass(x, y):
        dx = x - 7.5
        dy = y - 7.5
        r = math.sqrt(dx * dx + dy * dy)
        if r > 7.4:
            return (24, 28, 36)  # dark rim
        # Bright crisp pixel-art specular glints (upper-left + lower-right cyan/magenta reflection)
        if (x in (4, 5) and y in (10, 11)) or (x == 6 and y == 11):
            return (215, 248, 255)
        if x == 10 and y == 4:
            return (168, 120, 255)
        if r < 2.2:
            return (12, 20, 38)  # deep dark inner pupil
        if r < 4.2:
            return (26, 78, 132) if (x + y) > 14 else (20, 56, 102)
        if r < 6.0:
            return (42, 152, 168) if y > 7 else (56, 78, 164)
        return (34, 62, 116)

    # 10. Rear LCD Screen (MC pixel-art miniature viewfinder scene + green AF box!)
    def px_lcd_rear(x, y):
        if x == 0 or x == 15 or y == 0 or y == 15:
            return (20, 24, 30)  # thin dark bezel
        # Bottom HUD strip
        if y == 1:
            return (235, 242, 250) if x in (2, 3, 6, 7, 11, 12, 13) else (16, 20, 26)
        # Green AF reticle box in center
        if ((x in (6, 9) and 6 <= y <= 10) or (y in (6, 10) and 6 <= x <= 9)):
            return (64, 238, 138)
        # Cute miniature MC horizon: blue sky -> sunset glow -> green grass hills
        if y >= 10:
            if x in (12, 13) and y in (12, 13):
                return (255, 238, 168)  # mini sun
            return (78, 148, 218)
        if y in (7, 8, 9):
            return (112, 178, 224)
        if y >= 4:
            return (62, 126, 76) if (x + y) % 2 == 0 else (52, 110, 66)
        return (44, 86, 56)

    # 11. Top Shoulder OLED Status Display
    def px_lcd_top(x, y):
        if x == 0 or x == 15 or y == 0 or y == 15:
            return (22, 26, 32)
        # Crisp cyan digital readout pixels
        if y in (10, 11) and x in (2, 3, 4, 6, 7, 9, 10, 12, 13):
            return (112, 232, 245)
        if y in (5, 6) and x in (2, 3, 5, 6, 7, 8, 11, 12):
            return (86, 198, 218)
        return (18, 34, 44)

    # 12. Knurled Mode / Control Dial
    def px_dial(x, y):
        base = p['dial']
        if y == 15:
            return (224, 230, 238) if x in (7, 8) else shade(base, 1.25)
        if x % 2 == 0:
            return shade(base, 1.30)
        return shade(base, 0.72)

    # 13. Rubber eyecup / thumb grip
    def px_rubber(x, y):
        base = p['rubber']
        return shade(base, 0.92 + 0.14 * hash2(x, y, 71))

    # 14. Crimson REC dot / alignment dot
    def px_red_dot(x, y):
        if y >= 11:
            return (255, 112, 108)
        if y <= 2:
            return (156, 24, 24)
        return (228, 48, 46)

    # 15. Brass hot-shoe contacts / tripod thread
    def px_brass(x, y):
        if y >= 11:
            return (248, 214, 116)
        if y <= 2:
            return (164, 124, 42)
        return (218, 174, 72)

    # 16. Satin chassis metal
    def px_chassis(x, y):
        base = p['chassis']
        if x == 0 or y == 15:
            return shade(base, 1.15)
        if x == 15 or y == 0:
            return shade(base, 0.80)
        return shade(base, 0.96 + 0.08 * hash2(x, y, 83))

    fill_tile_16('leather', px_leather)
    fill_tile_16('top_metal', px_top_metal)
    fill_tile_16('chrome', px_chrome)
    fill_tile_16('accent', px_accent)
    fill_tile_16('barrel', px_barrel)
    fill_tile_16('lens_grip', px_lens_grip)
    fill_tile_16('mid_barrel', px_mid)
    fill_tile_16('hood', px_hood)
    fill_tile_16('glass', px_glass)
    fill_tile_16('lcd_rear', px_lcd_rear)
    fill_tile_16('lcd_top', px_lcd_top)
    fill_tile_16('dial', px_dial)
    fill_tile_16('rubber', px_rubber)
    fill_tile_16('red_dot', px_red_dot)
    fill_tile_16('brass', px_brass)
    fill_tile_16('chassis', px_chassis)

    img = bpy.data.images.new(name=f"McCamAtlas_{style_idx}", width=W, height=H, alpha=False)
    img.colorspace_settings.name = 'sRGB'
    img.pixels.foreach_set(buf)
    img.filepath_raw = out_png_path
    img.file_format = 'PNG'
    img.save()
    print(f"[Blender-MC] Saved 128x128 pixel-art atlas: {out_png_path}")
    return img


# ==============================================================================
# CRISP BLOCKY / OCTAGONAL MC-STYLIZED GEOMETRY BUILDERS WITH EXPLICIT TILE UVS
# ==============================================================================
def set_face_uv_rect(bm, uv_layer, tile_name):
    u0, v0, u1, v1 = tile_uv_rect(tile_name)
    for f in bm.faces:
        f.smooth = False  # Crisp flat Minecraft shading!
        n = len(f.loops)
        if n == 4:
            coords = [(u0, v0), (u1, v0), (u1, v1), (u0, v1)]
            for i, loop in enumerate(f.loops):
                loop[uv_layer].uv = coords[i]
        else:
            # Radial / polygon map inside tile rect
            cx = (u0 + u1) * 0.5
            cy = (v0 + v1) * 0.5
            rx = (u1 - u0) * 0.48
            ry = (v1 - v0) * 0.48
            for i, loop in enumerate(f.loops):
                ang = (2.0 * math.pi * i) / max(1, n)
                loop[uv_layer].uv = (cx + math.cos(ang) * rx, cy + math.sin(ang) * ry)


def add_mc_box(name, size, loc=(0, 0, 0), rot=(0, 0, 0), tile='leather', chamfer=0.0, col=None, mat=None):
    bm = bmesh.new()
    uv_layer = bm.loops.layers.uv.new("UVMap")
    bmesh.ops.create_cube(bm, size=1.0)
    bmesh.ops.scale(bm, vec=Vector(size), verts=bm.verts)
    if chamfer > 0.0:
        bmesh.ops.bevel(
            bm,
            geom=list(bm.edges),
            offset=chamfer,
            offset_type='OFFSET',
            segments=1,  # Crisp 1-step voxel-style chamfer!
            profile=0.5,
            affect='EDGES',
            clamp_overlap=True,
        )
    set_face_uv_rect(bm, uv_layer, tile)
    mesh = bpy.data.meshes.new(name)
    bm.to_mesh(mesh)
    bm.free()
    obj = bpy.data.objects.new(name, mesh)
    obj.location = Vector(loc)
    obj.rotation_euler = Euler(rot, 'XYZ')
    (col or bpy.context.scene.collection).objects.link(obj)
    if mat:
        obj.data.materials.append(mat)
    return obj


def add_mc_oct_cyl(name, r1, r2, depth, segs=8, loc=(0, 0, 0), rot=(0, 0, 0),
                   tile='barrel', cap_tile=None, col=None, mat=None):
    """Creates a crisp Minecraft-friendly octagonal (8-sided or 12-sided) cylinder with clean tile UVs."""
    bm = bmesh.new()
    uv_layer = bm.loops.layers.uv.new("UVMap")
    bmesh.ops.create_cone(
        bm,
        cap_ends=True,
        cap_tris=False,
        segments=segs,
        radius1=r1,
        radius2=r2,
        depth=depth,
    )
    # Rotate half-segment so flat faces align cleanly to MC axes (horizontal/vertical)
    bmesh.ops.rotate(bm, verts=bm.verts, cent=(0, 0, 0), matrix=Euler((0, 0, math.pi / segs), 'XYZ').to_matrix())

    u0, v0, u1, v1 = tile_uv_rect(tile)
    cu0, cv0, cu1, cv1 = tile_uv_rect(cap_tile or tile)
    for f in bm.faces:
        f.smooth = False
        n = len(f.loops)
        if n == 4:
            coords = [(u0, v0), (u1, v0), (u1, v1), (u0, v1)]
            for i, loop in enumerate(f.loops):
                loop[uv_layer].uv = coords[i]
        else:
            cx, cy = (cu0 + cu1) * 0.5, (cv0 + cv1) * 0.5
            rx, ry = (cu1 - cu0) * 0.48, (cv1 - cv0) * 0.48
            for loop in f.loops:
                vx, vy = loop.vert.co.x, loop.vert.co.y
                rm = max(1e-4, max(r1, r2))
                loop[uv_layer].uv = (cx + (vx / rm) * rx, cy + (vy / rm) * ry)

    mesh = bpy.data.meshes.new(name)
    bm.to_mesh(mesh)
    bm.free()
    obj = bpy.data.objects.new(name, mesh)
    obj.location = Vector(loc)
    obj.rotation_euler = Euler(rot, 'XYZ')
    (col or bpy.context.scene.collection).objects.link(obj)
    if mat:
        obj.data.materials.append(mat)
    return obj


def add_mc_evf_hump(name, tile='top_metal', col=None, mat=None):
    """Crisp blocky-chamfered pentaprism EVF hump matching Minecraft's angular silhouette."""
    bm = bmesh.new()
    uv_layer = bm.loops.layers.uv.new("UVMap")
    # 2 clean stepped trapezoidal tiers
    specs = [
        (0.112, 0.096, 0.072, -0.092),
        (0.160, 0.082, 0.062, -0.090),
        (0.194, 0.056, 0.044, -0.078),
    ]
    rings = []
    for (z, hw, yf, yb) in specs:
        pts = [(-hw, yf), (hw, yf), (hw, yb), (-hw, yb)]
        rings.append([bm.verts.new((px, py, z)) for (px, py) in pts])
    for li in range(len(rings) - 1):
        r0, r1 = rings[li], rings[li + 1]
        for i in range(4):
            j = (i + 1) % 4
            bm.faces.new((r0[i], r0[j], r1[j], r1[i]))
    bm.faces.new(list(reversed(rings[0])))
    bm.faces.new(rings[-1])
    bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
    set_face_uv_rect(bm, uv_layer, tile)
    mesh = bpy.data.meshes.new(name)
    bm.to_mesh(mesh)
    bm.free()
    obj = bpy.data.objects.new(name, mesh)
    (col or bpy.context.scene.collection).objects.link(obj)
    if mat:
        obj.data.materials.append(mat)
    return obj


def add_mc_tulip_hood(name, y_base, r_inner, r_outer, tile='hood', col=None, mat=None):
    """Crisp 8-sided octagonal 4-petal tulip lens hood (classic MC blocky-stylized look!)."""
    bm = bmesh.new()
    uv_layer = bm.loops.layers.uv.new("UVMap")
    segs = 8
    o_back, o_front, i_back, i_front = [], [], [], []
    for s in range(segs):
        ang = (2.0 * math.pi * (s + 0.5)) / segs
        # Top/bottom petals longer (+0.058), left/right scalloped (+0.024)
        c2 = math.cos(2.0 * ang)
        ext = 0.041 - 0.018 * c2
        ca, sa = math.cos(ang), math.sin(ang)
        o_back.append(bm.verts.new((ca * r_outer, y_base, sa * r_outer)))
        o_front.append(bm.verts.new((ca * (r_outer * 1.06), y_base + ext, sa * (r_outer * 1.06))))
        i_back.append(bm.verts.new((ca * r_inner, y_base, sa * r_inner)))
        i_front.append(bm.verts.new((ca * (r_inner * 1.06), y_base + ext, sa * (r_inner * 1.06))))

    for s in range(segs):
        ns = (s + 1) % segs
        bm.faces.new((o_back[s], o_front[s], o_front[ns], o_back[ns]))
        bm.faces.new((i_back[ns], i_front[ns], i_front[s], i_back[s]))
        bm.faces.new((o_front[s], i_front[s], i_front[ns], o_front[ns]))
        bm.faces.new((i_back[s], o_back[s], o_back[ns], i_back[ns]))
    bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
    set_face_uv_rect(bm, uv_layer, tile)
    mesh = bpy.data.meshes.new(name)
    bm.to_mesh(mesh)
    bm.free()
    obj = bpy.data.objects.new(name, mesh)
    (col or bpy.context.scene.collection).objects.link(obj)
    if mat:
        obj.data.materials.append(mat)
    return obj


def build_mc_camera(preview_mat):
    scene = bpy.context.scene
    col_body = bpy.data.collections.new("CameraBody")
    col_mid = bpy.data.collections.new("CameraMid")
    col_front = bpy.data.collections.new("CameraFront")
    scene.collection.children.link(col_body)
    scene.collection.children.link(col_mid)
    scene.collection.children.link(col_front)

    rot_y90 = (math.pi * 0.5, 0.0, 0.0)

    # ==========================================================================
    # PART 0: BLOCKY-STYLIZED MC CHASSIS + GRIP + EVF + DIALS + BASE LENS
    # ==========================================================================
    # 1. Main leatherette chassis + stepped brushed metal top deck & bottom baseplate
    add_mc_box("ChassisBody", (0.400, 0.160, 0.164), loc=(0.0, -0.006, -0.012), tile='leather', chamfer=0.008, col=col_body, mat=preview_mat)
    add_mc_box("TopDeck", (0.408, 0.166, 0.046), loc=(0.0, -0.006, 0.092), tile='top_metal', chamfer=0.006, col=col_body, mat=preview_mat)
    add_mc_box("BottomPlate", (0.406, 0.164, 0.026), loc=(0.0, -0.006, -0.106), tile='top_metal', chamfer=0.004, col=col_body, mat=preview_mat)
    add_mc_oct_cyl("TripodSocket", 0.024, 0.024, 0.008, segs=8, loc=(0.0, 0.0, -0.121), tile='brass', col=col_body, mat=preview_mat)

    # 2. Crisp blocky ergonomic right-hand grip (+X side) + rear thumb rest
    add_mc_box("RightGripMain", (0.108, 0.166, 0.196), loc=(0.166, 0.044, -0.010), tile='leather', chamfer=0.012, col=col_body, mat=preview_mat)
    add_mc_box("RightGripSide", (0.024, 0.126, 0.168), loc=(0.222, 0.032, -0.012), tile='leather', chamfer=0.006, col=col_body, mat=preview_mat)
    add_mc_box("ThumbRest", (0.088, 0.024, 0.022), loc=(0.146, -0.092, 0.068), tile='rubber', chamfer=0.004, col=col_body, mat=preview_mat)

    # 3. Slanted shutter step + front dial + metallic shutter collar + accent shutter button + REC + Top OLED
    add_mc_box("ShutterDeck", (0.098, 0.086, 0.034), loc=(0.164, 0.066, 0.094), rot=(-0.22, 0.0, 0.0), tile='top_metal', chamfer=0.005, col=col_body, mat=preview_mat)
    add_mc_oct_cyl("FrontDial", 0.024, 0.024, 0.014, segs=8, loc=(0.166, 0.124, 0.060), rot=rot_y90, tile='dial', col=col_body, mat=preview_mat)
    add_mc_oct_cyl("ShutterCollar", 0.026, 0.022, 0.014, segs=8, loc=(0.164, 0.070, 0.118), rot=(-0.20, 0.0, 0.0), tile='chrome', col=col_body, mat=preview_mat)
    add_mc_oct_cyl("ShutterBtn", 0.017, 0.017, 0.016, segs=8, loc=(0.164, 0.072, 0.129), rot=(-0.20, 0.0, 0.0), tile='accent', col=col_body, mat=preview_mat)
    add_mc_oct_cyl("RecBtn", 0.011, 0.011, 0.010, segs=8, loc=(0.114, 0.016, 0.120), tile='red_dot', col=col_body, mat=preview_mat)
    add_mc_box("TopOledBezel", (0.086, 0.056, 0.008), loc=(0.136, -0.042, 0.117), tile='chassis', col=col_body, mat=preview_mat)
    add_mc_box("TopOled", (0.074, 0.046, 0.005), loc=(0.136, -0.042, 0.121), tile='lcd_top', col=col_body, mat=preview_mat)

    # 4. Crisp Blocky-Chamfered Pentaprism EVF + Hot Shoe + Brass Pin + Rubber Eyecup
    add_mc_evf_hump("EvfPentaprism", tile='top_metal', col=col_body, mat=preview_mat)
    add_mc_box("HotShoeBase", (0.072, 0.066, 0.008), loc=(0.0, -0.016, 0.198), tile='chrome', col=col_body, mat=preview_mat)
    add_mc_box("HotShoeRailL", (0.013, 0.064, 0.012), loc=(-0.030, -0.016, 0.205), tile='chrome', col=col_body, mat=preview_mat)
    add_mc_box("HotShoeRailR", (0.013, 0.064, 0.012), loc=(0.030, -0.016, 0.205), tile='chrome', col=col_body, mat=preview_mat)
    add_mc_box("HotShoePin", (0.018, 0.018, 0.006), loc=(0.0, -0.014, 0.205), tile='brass', col=col_body, mat=preview_mat)
    add_mc_box("Eyecup", (0.102, 0.034, 0.062), loc=(0.0, -0.106, 0.152), tile='rubber', chamfer=0.005, col=col_body, mat=preview_mat)
    add_mc_box("EyecupLens", (0.062, 0.008, 0.038), loc=(0.0, -0.123, 0.152), tile='glass', col=col_body, mat=preview_mat)

    # 5. Octagonal Top Mode Dial & EV Dial
    add_mc_oct_cyl("ModeDial", 0.042, 0.040, 0.032, segs=8, loc=(-0.142, -0.014, 0.130), tile='dial', col=col_body, mat=preview_mat)
    add_mc_oct_cyl("ModeDialCap", 0.016, 0.016, 0.008, segs=8, loc=(-0.142, -0.014, 0.148), tile='chrome', col=col_body, mat=preview_mat)
    add_mc_oct_cyl("EvDial", 0.026, 0.026, 0.024, segs=8, loc=(0.184, -0.048, 0.126), tile='dial', col=col_body, mat=preview_mat)

    # 6. Rear Pixel-Art Viewfinder LCD Screen + Blocky D-Pad & Buttons (-Y face)
    add_mc_box("RearLcdFrame", (0.256, 0.018, 0.156), loc=(-0.044, -0.092, -0.014), tile='chassis', chamfer=0.003, col=col_body, mat=preview_mat)
    lcd_obj = add_mc_box("RearLcdScreen", (0.232, 0.006, 0.134), loc=(-0.044, -0.101, -0.014), tile='lcd_rear', col=col_body, mat=preview_mat)
    # Orient RearLcdScreen UV so sky is on top (+Z) and grass is on bottom (-Z)
    u0, v0, u1, v1 = tile_uv_rect('lcd_rear')
    uv_d = lcd_obj.data.uv_layers.active.data
    for poly in lcd_obj.data.polygons:
        for li in poly.loop_indices:
            co = lcd_obj.data.vertices[lcd_obj.data.loops[li].vertex_index].co
            u = u0 + (u1 - u0) * (1.0 - (co.x + 0.116) / 0.232)
            v = v0 + (v1 - v0) * ((co.z + 0.067) / 0.134)
            uv_d[li].uv = (max(u0, min(u1, u)), max(v0, min(v1, v)))
    add_mc_oct_cyl("RearDpad", 0.034, 0.034, 0.010, segs=8, loc=(0.138, -0.091, -0.046), rot=rot_y90, tile='dial', col=col_body, mat=preview_mat)
    add_mc_box("AfJoystick", (0.020, 0.014, 0.020), loc=(0.128, -0.093, 0.022), tile='dial', chamfer=0.003, col=col_body, mat=preview_mat)
    for bi, (bx, bz) in enumerate([(0.104, 0.046), (0.164, 0.022), (0.106, -0.014), (0.168, -0.078)]):
        add_mc_box(f"RearBtn{bi}", (0.016, 0.010, 0.016), loc=(bx, -0.090, bz), tile='dial', col=col_body, mat=preview_mat)

    # 7. Crisp Strap Lugs (+X / -X)
    for side, sname in [(-1.0, "L"), (1.0, "R")]:
        add_mc_box(f"StrapLug{sname}", (0.026, 0.040, 0.026), loc=(side * 0.214, -0.004, 0.048), tile='chrome', chamfer=0.003, col=col_body, mat=preview_mat)

    # 8. Octagonal MC-Stylized Pro Lens Base Barrel
    add_mc_oct_cyl("BayonetMount", 0.114, 0.110, 0.024, segs=8, loc=(0.0, 0.086, -0.008), rot=rot_y90, tile='chrome', col=col_body, mat=preview_mat)
    add_mc_box("LensRelease", (0.020, 0.014, 0.020), loc=(-0.124, 0.080, -0.036), tile='dial', col=col_body, mat=preview_mat)
    add_mc_box("AfLamp", (0.016, 0.012, 0.016), loc=(0.112, 0.080, 0.056), tile='accent', col=col_body, mat=preview_mat)
    add_mc_oct_cyl("AccentRing", 0.106, 0.106, 0.020, segs=8, loc=(0.0, 0.108, -0.008), rot=rot_y90, tile='accent', col=col_body, mat=preview_mat)
    add_mc_oct_cyl("BaseBarrel", 0.104, 0.102, 0.096, segs=8, loc=(0.0, 0.166, -0.008), rot=rot_y90, tile='barrel', col=col_body, mat=preview_mat)
    add_mc_oct_cyl("ZoomGripBand", 0.108, 0.108, 0.058, segs=8, loc=(0.0, 0.168, -0.008), rot=rot_y90, tile='lens_grip', col=col_body, mat=preview_mat)
    add_mc_box("AfSwitch", (0.018, 0.042, 0.026), loc=(-0.104, 0.132, 0.004), tile='chassis', col=col_body, mat=preview_mat)
    add_mc_box("LensRedDot", (0.012, 0.012, 0.008), loc=(0.0, 0.122, 0.099), tile='red_dot', col=col_body, mat=preview_mat)

    # ==========================================================================
    # PART 1: TELESCOPING OCTAGONAL MID BARREL (extended inner sleeve -> ZERO gap even at 200mm!)
    # ==========================================================================
    add_mc_oct_cyl("MidBarrel", 0.090, 0.088, 0.220, segs=8, loc=(0.0, 0.178, -0.008), rot=rot_y90, tile='mid_barrel', col=col_mid, mat=preview_mat)
    add_mc_oct_cyl("MidChromeRing", 0.092, 0.092, 0.014, segs=8, loc=(0.0, 0.278, -0.008), rot=rot_y90, tile='chrome', col=col_mid, mat=preview_mat)

    # ==========================================================================
    # PART 2: FRONT OCTAGONAL BARREL + 4-PETAL BLOCKY TULIP HOOD + PIXEL GLASS (extended inner sleeve!)
    # ==========================================================================
    add_mc_oct_cyl("FrontBarrel", 0.082, 0.086, 0.210, segs=8, loc=(0.0, 0.234, -0.008), rot=rot_y90, tile='barrel', col=col_front, mat=preview_mat)
    add_mc_oct_cyl("FrontGripRing", 0.088, 0.088, 0.036, segs=8, loc=(0.0, 0.296, -0.008), rot=rot_y90, tile='lens_grip', col=col_front, mat=preview_mat)
    # Recessed pixel-art multi-coated sapphire glass element
    add_mc_oct_cyl("FrontGlass", 0.072, 0.068, 0.016, segs=8, loc=(0.0, 0.332, -0.008), rot=rot_y90, tile='rubber', cap_tile='glass', col=col_front, mat=preview_mat)
    # Crisp 8-sided 4-petal MC Tulip Lens Hood
    hood = add_mc_tulip_hood("TulipHood", y_base=0.330, r_inner=0.078, r_outer=0.089, tile='hood', col=col_front, mat=preview_mat)
    hood.location = Vector((0.0, 0.0, -0.008))

    return col_body, col_mid, col_front


def join_collection(col, out_name):
    objs = list(col.objects)
    bpy.ops.object.select_all(action='DESELECT')
    for o in objs:
        o.select_set(True)
    bpy.context.view_layer.objects.active = objs[0]
    bpy.ops.object.join()
    joined = bpy.context.active_object
    joined.name = out_name
    bpy.ops.object.transform_apply(location=True, rotation=True, scale=True)
    return joined


def export_mc_obj(obj, filepath):
    """Exports mesh in exact MC right-handed space: Blender (bx, by, bz) -> MC (-bx, bz, by)."""
    depsgraph = bpy.context.evaluated_depsgraph_get()
    eval_obj = obj.evaluated_get(depsgraph)
    mesh = eval_obj.to_mesh()
    uv_layer = mesh.uv_layers.active.data if mesh.uv_layers.active else None

    with open(filepath, "w", encoding="utf-8", newline="\n") as f:
        f.write(f"# MC-Stylized Flagship Camera Part: {obj.name}\n")
        for v in mesh.vertices:
            bx, by, bz = v.co.x, v.co.y, v.co.z
            f.write(f"v {-bx:.5f} {bz:.5f} {by:.5f}\n")
        if uv_layer is not None:
            for loop in mesh.loops:
                uv = uv_layer[loop.index].uv
                f.write(f"vt {uv.x:.5f} {uv.y:.5f}\n")
        for poly in mesh.polygons:
            fn = poly.normal
            f.write(f"vn {-fn.x:.5f} {fn.z:.5f} {fn.y:.5f}\n")

        for pi, poly in enumerate(mesh.polygons):
            lids = list(poly.loop_indices)
            ni = pi + 1
            n = len(lids)
            if n == 3 or n == 4:
                toks = [f"{mesh.loops[li].vertex_index + 1}/{li + 1}/{ni}" for li in lids]
                f.write("f " + " ".join(toks) + "\n")
            else:
                for k in range(1, n - 1):
                    tri = [lids[0], lids[k], lids[k + 1]]
                    toks = [f"{mesh.loops[li].vertex_index + 1}/{li + 1}/{ni}" for li in tri]
                    f.write("f " + " ".join(toks) + "\n")

    eval_obj.to_mesh_clear()
    print(f"[Blender-MC] Exported OBJ: {filepath} ({len(obj.data.polygons)} polys)")


def render_preview(atlas_img, out_path):
    scene = bpy.context.scene
    scene.render.engine = 'CYCLES'
    scene.cycles.device = 'CPU'
    scene.cycles.samples = 24
    scene.cycles.use_denoising = True

    world = bpy.data.worlds.new("McPreviewWorld")
    scene.world = world
    world.use_nodes = True
    bg = world.node_tree.nodes.get("Background")
    if bg:
        bg.inputs['Color'].default_value = (0.48, 0.54, 0.62, 1.0)
        bg.inputs['Strength'].default_value = 1.0

    ld = bpy.data.lights.new("Sun", type='SUN')
    ld.energy = 3.2
    lo = bpy.data.objects.new("Sun", ld)
    lo.rotation_euler = Euler((0.65, 0.25, -0.75), 'XYZ')
    scene.collection.objects.link(lo)

    cam_d = bpy.data.cameras.new("PreviewCam")
    cam_d.lens = 64.0
    cam_o = bpy.data.objects.new("PreviewCam", cam_d)
    cam_o.location = Vector((0.62, 0.78, 0.36))
    cam_o.rotation_euler = (Vector((0.0, 0.11, 0.02)) - cam_o.location).to_track_quat('-Z', 'Y').to_euler()
    scene.collection.objects.link(cam_o)
    scene.camera = cam_o

    scene.render.resolution_x = 800
    scene.render.resolution_y = 540
    scene.render.image_settings.file_format = 'PNG'
    scene.render.filepath = out_path
    bpy.ops.render.render(write_still=True)


def main():
    bpy.ops.wm.read_factory_settings(use_empty=True)

    # Generate all 3 crisp 128x128 MC pixel-art atlases!
    img0 = build_pixel_atlas(0, os.path.join(OUT_DIR, "camera_style_0.png"))
    build_pixel_atlas(1, os.path.join(OUT_DIR, "camera_style_1.png"))
    build_pixel_atlas(2, os.path.join(OUT_DIR, "camera_style_2.png"))

    # Create Nearest-filtered pixel-art preview material in Blender
    mat = bpy.data.materials.new("McPixelMat")
    mat.use_nodes = True
    nt = mat.node_tree
    bsdf = nt.nodes.get("Principled BSDF")
    bsdf.inputs['Roughness'].default_value = 0.72
    tex = nt.nodes.new('ShaderNodeTexImage')
    tex.image = img0
    tex.interpolation = 'Closest'  # Razor-sharp GL_NEAREST MC pixels!
    nt.links.new(tex.outputs['Color'], bsdf.inputs['Base Color'])

    col_body, col_mid, col_front = build_mc_camera(mat)
    obj_body = join_collection(col_body, "CameraBody")
    obj_mid = join_collection(col_mid, "CameraMid")
    obj_front = join_collection(col_front, "CameraFront")

    bpy.ops.wm.save_as_mainfile(filepath=BLEND_OUT)
    print(f"[Blender-MC] Saved MC-style .blend: {BLEND_OUT}")

    export_mc_obj(obj_body, os.path.join(OUT_DIR, "camera_body.obj"))
    export_mc_obj(obj_mid, os.path.join(OUT_DIR, "camera_mid.obj"))
    export_mc_obj(obj_front, os.path.join(OUT_DIR, "camera_front.obj"))

    # Also build & export matching MC-Stylized Carbon-Fiber Tripod + Ball Head (tripod_mc.obj)!
    col_tripod = build_mc_tripod(mat)
    obj_tripod = join_collection(col_tripod, "CameraTripod")
    export_mc_obj(obj_tripod, os.path.join(OUT_DIR, "tripod_mc.obj"))

    # Also build & export matching MC-Stylized Hardcover Photo Album (album_mc.obj)!
    col_album = build_mc_album(mat)
    obj_album = join_collection(col_album, "PhotoAlbum")
    export_mc_obj(obj_album, os.path.join(OUT_DIR, "album_mc.obj"))

    render_preview(img0, PREVIEW_OUT)
    print("[Blender-MC] ALL DONE!")


def add_mc_strut(name, p0, p1, r0, r1, segs=8, tile='barrel', col=None, mat=None):
    """Creates a crisp octagonal MC-stylized strut between Blender points p0 and p1."""
    v0 = Vector(p0)
    v1 = Vector(p1)
    diff = v1 - v0
    length = diff.length
    mid = (v0 + v1) * 0.5
    rot_q = diff.normalized().to_track_quat('Z', 'Y')
    return add_mc_oct_cyl(name, r0, r1, length, segs=segs, loc=mid, rot=rot_q.to_euler(), tile=tile, col=col, mat=mat)


def build_mc_tripod(preview_mat):
    """
    MC-Stylized Carbon-Fiber Tripod + Ball Head + Quick-Release Plate (y=0.0..1.24 in MC = z=0.0..1.24 in Blender).
    Matches CIEN R1 camera's exact octagonal flat-shaded pixel-art aesthetic!
    """
    col = bpy.data.collections.new("CameraTripod")
    bpy.context.scene.collection.children.link(col)

    # 1. 3 Splayed Telescoping Carbon-Fiber Legs (with rubber feet, 2 chrome leg-lock collars, & orange trim!)
    for i in range(3):
        ang = math.radians(i * 120.0 + 30.0)
        fx = math.cos(ang) * 0.36
        fy = math.sin(ang) * 0.36
        tx = math.cos(ang) * 0.055
        ty = math.sin(ang) * 0.055
        p_foot = Vector((fx, fy, 0.0))
        p_top = Vector((tx, ty, 1.02))
        p_m1 = p_foot.lerp(p_top, 0.36)
        p_m2 = p_foot.lerp(p_top, 0.68)

        # Rubber spiked foot pad
        add_mc_strut(f"LegFoot{i}", p_foot, p_foot.lerp(p_top, 0.05), 0.022, 0.017, segs=8, tile='rubber', col=col, mat=preview_mat)
        # Lower slim carbon tube
        add_mc_strut(f"LegLow{i}", p_foot.lerp(p_top, 0.05), p_m1, 0.014, 0.015, segs=8, tile='mid_barrel', col=col, mat=preview_mat)
        # Lower twist-lock collar
        add_mc_strut(f"LegLock1_{i}", p_foot.lerp(p_top, 0.34), p_foot.lerp(p_top, 0.39), 0.021, 0.021, segs=8, tile='chrome', col=col, mat=preview_mat)
        # Mid carbon tube
        add_mc_strut(f"LegMid{i}", p_m1, p_m2, 0.019, 0.020, segs=8, tile='barrel', col=col, mat=preview_mat)
        # Upper twist-lock collar
        add_mc_strut(f"LegLock2_{i}", p_foot.lerp(p_top, 0.66), p_foot.lerp(p_top, 0.71), 0.026, 0.026, segs=8, tile='chrome', col=col, mat=preview_mat)
        # Upper thick carbon leg + rubberized shoulder grip
        add_mc_strut(f"LegUp{i}", p_m2, p_top, 0.024, 0.025, segs=8, tile='leather', col=col, mat=preview_mat)
        # Signature CIEN R1 orange anodized leg-hinge ring
        add_mc_strut(f"LegAccent{i}", p_foot.lerp(p_top, 0.92), p_foot.lerp(p_top, 0.96), 0.027, 0.027, segs=8, tile='accent', col=col, mat=preview_mat)

    # 2. Central Spider Hub + Center Column + Locking Collar
    add_mc_oct_cyl("SpiderHub", 0.072, 0.068, 0.064, segs=8, loc=(0, 0, 1.02), tile='top_metal', col=col, mat=preview_mat)
    add_mc_oct_cyl("CenterCol", 0.028, 0.028, 0.30, segs=8, loc=(0, 0, 1.01), tile='barrel', col=col, mat=preview_mat)
    add_mc_oct_cyl("ColHook", 0.016, 0.012, 0.032, segs=8, loc=(0, 0, 0.85), tile='chrome', col=col, mat=preview_mat)
    add_mc_oct_cyl("ColLock", 0.044, 0.044, 0.024, segs=8, loc=(0, 0, 1.07), tile='accent', col=col, mat=preview_mat)

    # 3. Sculpted Octagonal Ball Head + Tension Knob + Quick-Release Clamp Plate
    add_mc_oct_cyl("HeadBase", 0.056, 0.052, 0.032, segs=8, loc=(0, 0, 1.155), tile='chassis', col=col, mat=preview_mat)
    add_mc_oct_cyl("BallSphere", 0.040, 0.040, 0.052, segs=8, loc=(0, 0, 1.192), tile='chrome', col=col, mat=preview_mat)
    add_mc_oct_cyl("HeadKnob", 0.022, 0.020, 0.038, segs=8, loc=(0.066, 0, 1.168), rot=(0, math.pi * 0.5, 0), tile='dial', col=col, mat=preview_mat)
    add_mc_box("QrClamp", (0.145, 0.120, 0.026), loc=(0, 0, 1.228), tile='top_metal', chamfer=0.005, col=col, mat=preview_mat)
    add_mc_box("QrPad", (0.118, 0.096, 0.008), loc=(0, 0, 1.242), tile='rubber', col=col, mat=preview_mat)

    return col


def build_mc_album(preview_mat):
    """
    MC-Stylized Hardcover Archival Photo Album (centered at origin, ~0.46 x 0.12 x 0.56).
    Matches CIEN R1's crisp pixel-art blocky aesthetic: matte charcoal leather cover,
    cream stacked pages, brass corner protectors, spine ridges, recessed landscape photo window,
    crimson emblem dot, and side magnetic clasp!
    """
    col = bpy.data.collections.new("PhotoAlbum")
    bpy.context.scene.collection.children.link(col)

    # 1. Hardcover Front (+Y) & Back (-Y) Leather Boards + Spine (-X)
    add_mc_box("AlbumFrontCover", (0.44, 0.022, 0.54), loc=(0.01, 0.048, 0.0), tile='leather', chamfer=0.004, col=col, mat=preview_mat)
    add_mc_box("AlbumBackCover",  (0.44, 0.022, 0.54), loc=(0.01, -0.048, 0.0), tile='leather', chamfer=0.004, col=col, mat=preview_mat)
    add_mc_box("AlbumSpine",      (0.036, 0.118, 0.544), loc=(-0.206, 0.0, 0.0), tile='top_metal', chamfer=0.006, col=col, mat=preview_mat)

    # 2. Stacked Archival Paper Pages Block (clean bright edge peeking on 3 sides)
    add_mc_box("AlbumPagesMain",  (0.396, 0.078, 0.504), loc=(0.014, 0.0, 0.0), tile='chrome', chamfer=0.002, col=col, mat=preview_mat)
    # Subtle stepped page layers for crisp MC voxel book feel
    add_mc_box("AlbumPagesGroove1", (0.402, 0.014, 0.496), loc=(0.015, 0.018, 0.0), tile='lcd_top', col=col, mat=preview_mat)
    add_mc_box("AlbumPagesGroove2", (0.402, 0.014, 0.496), loc=(0.015, -0.018, 0.0), tile='lcd_top', col=col, mat=preview_mat)

    # 3. Spine Ribbed Brass/Accent Bands
    for bi, bz in enumerate([-0.19, -0.07, 0.07, 0.19]):
        add_mc_box(f"SpineBand{bi}", (0.044, 0.124, 0.018), loc=(-0.208, 0.0, bz), tile='brass', col=col, mat=preview_mat)

    # 4. Recessed Front Cover Photo Window Frame + Mini Pixel Landscape Photo (+Y face)
    add_mc_box("CoverFrameOuter", (0.280, 0.010, 0.210), loc=(0.024, 0.060, 0.065), tile='top_metal', chamfer=0.002, col=col, mat=preview_mat)
    photo_win = add_mc_box("CoverPhotoWin", (0.244, 0.006, 0.174), loc=(0.024, 0.064, 0.065), tile='lcd_rear', col=col, mat=preview_mat)
    u0, v0, u1, v1 = tile_uv_rect('lcd_rear')
    uv_d = photo_win.data.uv_layers.active.data
    for poly in photo_win.data.polygons:
        for li in poly.loop_indices:
            co = photo_win.data.vertices[photo_win.data.loops[li].vertex_index].co
            u = u0 + (u1 - u0) * ((co.x + 0.122) / 0.244)
            v = v0 + (v1 - v0) * ((co.z + 0.087) / 0.174)
            uv_d[li].uv = (max(u0, min(u1, u)), max(v0, min(v1, v)))

    # 5. Embossed Title Plate + Crimson Signature Dot below cover photo
    add_mc_box("CoverTitleBar", (0.180, 0.008, 0.026), loc=(0.036, 0.060, -0.108), tile='brass', col=col, mat=preview_mat)
    add_mc_box("CoverRedDot",   (0.024, 0.010, 0.024), loc=(-0.088, 0.061, -0.108), tile='red_dot', col=col, mat=preview_mat)

    # 6. 4 Brass Corner Protectors on Front & Back right corners
    for ci, cz in enumerate([-0.246, 0.246]):
        add_mc_box(f"CornerF{ci}", (0.056, 0.028, 0.056), loc=(0.206, 0.048, cz), tile='brass', chamfer=0.002, col=col, mat=preview_mat)
        add_mc_box(f"CornerB{ci}", (0.056, 0.028, 0.056), loc=(0.206, -0.048, cz), tile='brass', chamfer=0.002, col=col, mat=preview_mat)

    # 7. Side Leather Magnetic Clasp Strap (+X edge)
    add_mc_box("ClaspStrap", (0.095, 0.128, 0.064), loc=(0.195, 0.0, 0.0), tile='accent', chamfer=0.004, col=col, mat=preview_mat)
    add_mc_box("ClaspBuckle", (0.026, 0.018, 0.042), loc=(0.172, 0.064, 0.0), tile='brass', col=col, mat=preview_mat)

    return col


if __name__ == "__main__":
    main()
