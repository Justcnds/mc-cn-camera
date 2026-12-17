"""
Flagship Mirrorless Camera Blender 4.2 Generator, Cycles PBR Baker & Multi-Part OBJ Exporter.
Builds a museum-grade Sony A1 / Leica SL3 / Nikon Z8 inspired mirrorless camera with:
  - Chamfered magnesium-alloy chassis, sculpted curved ergonomic grip & thumb rest
  - Angled pentaprism EVF hump, metallic hot shoe with brass contacts, rubber eyecup & coated optic
  - Twin knurled top dials, slanted shutter deck, recessed command dials, top OLED & rear articulating LCD
  - 32-segment CNC telescoping G-Master/S-Line lens barrel, 36-rib tactile focus ring,
    true curved 4-petal tulip lens hood, and convex domed multi-coated sapphire front glass
  - 3 flagship studio-baked 1024x1024 PBR textures (0=黑银, 1=复古银黑, 2=白钛限定)
  - 3 telescoping OBJ parts exported in exact Minecraft right-handed space (+Z=lens front, +Y=up, -X=grip)
"""

import bpy
import bmesh
import math
import os
from mathutils import Vector, Matrix, Euler

OUT_DIR = r"E:\cursorProject\mc-cn-camera\src\hot\resources\cncamera_models"
BLEND_OUT = r"E:\cursorProject\mc-cn-camera\blender\flagship_camera.blend"
PREVIEW_OUT = r"E:\cursorProject\mc-cn-camera\blender\preview_camera.png"

os.makedirs(OUT_DIR, exist_ok=True)
os.makedirs(os.path.dirname(BLEND_OUT), exist_ok=True)


def clear_scene():
    bpy.ops.wm.read_factory_settings(use_empty=True)


def set_smooth_weighted(obj, angle_deg=38.0):
    mesh = obj.data
    bm = bmesh.new()
    bm.from_mesh(mesh)
    for f in bm.faces:
        f.smooth = True
    bm.to_mesh(mesh)
    bm.free()
    # Blender 4.2+: use Edge Split or sharp edges via bmesh for crisp shading on OBJ export
    bm = bmesh.new()
    bm.from_mesh(mesh)
    bm.edges.ensure_lookup_table()
    thresh = math.radians(angle_deg)
    sharp_edges = []
    for e in bm.edges:
        if len(e.link_faces) == 2:
            ang = e.calc_face_angle(0.0)
            if ang > thresh:
                sharp_edges.append(e)
    if sharp_edges:
        bmesh.ops.split_edges(bm, edges=sharp_edges)
    bm.to_mesh(mesh)
    bm.free()
    mesh.update()


def assign_mat(obj, mat):
    if len(obj.data.materials) == 0:
        obj.data.materials.append(mat)
    else:
        obj.data.materials[0] = mat


def add_bevel_box(name, size, loc=(0, 0, 0), rot=(0, 0, 0), bevel_w=0.008, bevel_seg=3, mat=None, col=None):
    bm = bmesh.new()
    bmesh.ops.create_cube(bm, size=1.0)
    bmesh.ops.scale(bm, vec=Vector(size), verts=bm.verts)
    if bevel_w > 0:
        bmesh.ops.bevel(
            bm,
            geom=list(bm.edges),
            offset=bevel_w,
            offset_type='OFFSET',
            segments=bevel_seg,
            profile=0.55,
            affect='EDGES',
            clamp_overlap=True,
        )
    mesh = bpy.data.meshes.new(name)
    bm.to_mesh(mesh)
    bm.free()
    obj = bpy.data.objects.new(name, mesh)
    obj.location = Vector(loc)
    obj.rotation_euler = Euler(rot, 'XYZ')
    (col or bpy.context.scene.collection).objects.link(obj)
    if mat:
        assign_mat(obj, mat)
    return obj


def add_cylinder(name, r1, r2, depth, segs=32, loc=(0, 0, 0), rot=(0, 0, 0),
                 bevel_w=0.002, bevel_seg=2, cap_ends=True, mat=None, col=None):
    bm = bmesh.new()
    bmesh.ops.create_cone(
        bm,
        cap_ends=cap_ends,
        cap_tris=False,
        segments=segs,
        radius1=r1,
        radius2=r2,
        depth=depth,
    )
    if bevel_w > 0 and cap_ends:
        cap_edges = [e for e in bm.edges if len(e.link_faces) == 2 and e.calc_face_angle(0.0) > 0.6]
        if cap_edges:
            bmesh.ops.bevel(
                bm,
                geom=cap_edges,
                offset=bevel_w,
                offset_type='OFFSET',
                segments=bevel_seg,
                profile=0.5,
                affect='EDGES',
                clamp_overlap=True,
            )
    mesh = bpy.data.meshes.new(name)
    bm.to_mesh(mesh)
    bm.free()
    obj = bpy.data.objects.new(name, mesh)
    obj.location = Vector(loc)
    obj.rotation_euler = Euler(rot, 'XYZ')
    (col or bpy.context.scene.collection).objects.link(obj)
    if mat:
        assign_mat(obj, mat)
    return obj


def add_knurled_dial(name, radius, height, teeth=28, tooth_depth=0.0022,
                     loc=(0, 0, 0), rot=(0, 0, 0), mat=None, col=None):
    """Creates a realistic CNC-knurled cylindrical camera dial with fluted gear teeth."""
    bm = bmesh.new()
    n = teeth * 2
    hz = height * 0.5
    bot_verts = []
    top_verts = []
    for i in range(n):
        ang = (2.0 * math.pi * i) / n
        r = radius if (i % 2 == 0) else (radius - tooth_depth)
        x = math.cos(ang) * r
        y = math.sin(ang) * r
        bot_verts.append(bm.verts.new((x, y, -hz)))
        top_verts.append(bm.verts.new((x, y, hz)))
    # Top & bottom chamfered centers
    c_bot = bm.verts.new((0, 0, -hz))
    c_top = bm.verts.new((0, 0, hz + 0.0018))
    for i in range(n):
        j = (i + 1) % n
        bm.faces.new((bot_verts[i], bot_verts[j], top_verts[j], top_verts[i]))
        bm.faces.new((c_bot, bot_verts[j], bot_verts[i]))
        bm.faces.new((c_top, top_verts[i], top_verts[j]))
    bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
    mesh = bpy.data.meshes.new(name)
    bm.to_mesh(mesh)
    bm.free()
    obj = bpy.data.objects.new(name, mesh)
    obj.location = Vector(loc)
    obj.rotation_euler = Euler(rot, 'XYZ')
    (col or bpy.context.scene.collection).objects.link(obj)
    if mat:
        assign_mat(obj, mat)
    return obj


def add_ribbed_lens_ring(name, r_inner, r_outer, length, ribs=36,
                         loc=(0, 0, 0), mat=None, col=None):
    """Creates a tactile 36-rib rubber focus/zoom ring aligned along +Y."""
    bm = bmesh.new()
    n = ribs * 2
    hy = length * 0.5
    v_back = []
    v_front = []
    for i in range(n):
        ang = (2.0 * math.pi * i) / n
        r = r_outer if (i % 2 == 0) else r_inner
        x = math.cos(ang) * r
        z = math.sin(ang) * r
        v_back.append(bm.verts.new((x, -hy, z)))
        v_front.append(bm.verts.new((x, hy, z)))
    for i in range(n):
        j = (i + 1) % n
        bm.faces.new((v_back[i], v_front[i], v_front[j], v_back[j]))
    # Cap front & back to an inner lip
    v_ib = [bm.verts.new((math.cos(2 * math.pi * i / n) * (r_inner - 0.003), -hy, math.sin(2 * math.pi * i / n) * (r_inner - 0.003))) for i in range(n)]
    v_if = [bm.verts.new((math.cos(2 * math.pi * i / n) * (r_inner - 0.003), hy, math.sin(2 * math.pi * i / n) * (r_inner - 0.003))) for i in range(n)]
    for i in range(n):
        j = (i + 1) % n
        bm.faces.new((v_ib[i], v_back[i], v_back[j], v_ib[j]))
        bm.faces.new((v_front[i], v_if[i], v_if[j], v_front[j]))
    bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
    mesh = bpy.data.meshes.new(name)
    bm.to_mesh(mesh)
    bm.free()
    obj = bpy.data.objects.new(name, mesh)
    obj.location = Vector(loc)
    (col or bpy.context.scene.collection).objects.link(obj)
    if mat:
        assign_mat(obj, mat)
    return obj


def add_sculpted_grip(name, mat=None, col=None):
    """Creates an organic, ergonomically contoured right-hand camera grip (+X side, protruding +Y)."""
    bm = bmesh.new()
    # Loft 6 vertical slices from bottom (z=-0.106) to top (z=+0.088)
    z_levels = [-0.106, -0.082, -0.030, 0.025, 0.065, 0.088]
    # Base cross-section in (x, y): wraps right side x in [0.115..0.226], y in [-0.055..0.145]
    rings = []
    for li, z in enumerate(z_levels):
        # Taper slightly at very bottom & top, and add finger contour swell in middle
        if li == 0:
            sx, sy, y_shift = 0.90, 0.88, -0.006
        elif li == 5:
            sx, sy, y_shift = 0.92, 0.82, -0.010
        elif li == 4:
            sx, sy, y_shift = 0.98, 0.94, -0.002
        else:
            sx, sy, y_shift = 1.02, 1.03, 0.004

        cx, cy = 0.168, 0.052 + y_shift
        rx, ry = 0.062 * sx, 0.088 * sy
        segs = 18
        ring = []
        for s in range(segs):
            a = (2.0 * math.pi * s) / segs
            # Superellipse (n=2.6) for authentic ergonomic camera grip curve
            ca, sa = math.cos(a), math.sin(a)
            px = cx + math.copysign(abs(ca) ** 0.78, ca) * rx
            py = cy + math.copysign(abs(sa) ** 0.78, sa) * ry
            # Subtle front-left finger groove facing the lens
            if ca < -0.15 and sa > 0.15:
                px += 0.010 * (-ca) * sa
                py -= 0.008 * (-ca) * sa
            ring.append(bm.verts.new((px, py, z)))
        rings.append(ring)

    segs = len(rings[0])
    for li in range(len(rings) - 1):
        r0, r1 = rings[li], rings[li + 1]
        for s in range(segs):
            ns = (s + 1) % segs
            bm.faces.new((r0[s], r0[ns], r1[ns], r1[s]))
    # Cap bottom & top
    bm.faces.new(list(reversed(rings[0])))
    bm.faces.new(rings[-1])
    bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
    mesh = bpy.data.meshes.new(name)
    bm.to_mesh(mesh)
    bm.free()
    obj = bpy.data.objects.new(name, mesh)
    (col or bpy.context.scene.collection).objects.link(obj)
    if mat:
        assign_mat(obj, mat)
    return obj


def add_pentaprism_evf(name, mat=None, col=None):
    """Creates a sleek chamfered Leica SL3 / Sony A1 trapezoidal pentaprism EVF housing."""
    bm = bmesh.new()
    # 3 stacked trapezoidal rings with smooth chamfered roof
    # (z, half_w_front, half_w_back, y_front, y_back)
    specs = [
        (0.114, 0.096, 0.102, 0.072, -0.096),
        (0.156, 0.082, 0.090, 0.064, -0.094),
        (0.190, 0.056, 0.066, 0.044, -0.082),
        (0.197, 0.044, 0.052, 0.032, -0.072),
    ]
    rings = []
    for (z, hwf, hwb, yf, yb) in specs:
        # 8-point chamfered octagon per layer
        cf = 0.014
        cb = 0.012
        pts = [
            (-hwf + cf, yf), (hwf - cf, yf),
            (hwf, yf - cf), (hwb, yb + cb),
            (hwb - cb, yb), (-hwb + cb, yb),
            (-hwb, yb + cb), (-hwf, yf - cf),
        ]
        rings.append([bm.verts.new((px, py, z)) for (px, py) in pts])
    n = len(rings[0])
    for li in range(len(rings) - 1):
        r0, r1 = rings[li], rings[li + 1]
        for i in range(n):
            j = (i + 1) % n
            bm.faces.new((r0[i], r0[j], r1[j], r1[i]))
    bm.faces.new(list(reversed(rings[0])))
    bm.faces.new(rings[-1])
    bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
    mesh = bpy.data.meshes.new(name)
    bm.to_mesh(mesh)
    bm.free()
    obj = bpy.data.objects.new(name, mesh)
    (col or bpy.context.scene.collection).objects.link(obj)
    if mat:
        assign_mat(obj, mat)
    return obj


def add_tulip_lens_hood(name, y_base, r_inner, r_outer, segs=48, mat=None, col=None):
    """Creates a true curved 4-petal sculpted tulip lens hood along +Y."""
    bm = bmesh.new()
    # 3 rings along Y: base ring, mid ring, sculpted petal front rim (outer & inner wall)
    outer_rings = []
    inner_rings = []
    for step in range(4):
        t = step / 3.0
        o_ring = []
        i_ring = []
        for s in range(segs):
            ang = (2.0 * math.pi * s) / segs
            # Top & bottom petals (sin^2) are long (+0.064), left & right (cos^2) are scalloped (+0.022)
            # With smooth tulip curve shaping
            c2 = math.cos(2.0 * ang)  # -1 at top/bottom (90,270), +1 at left/right (0,180)
            petal_ext = 0.043 - 0.022 * c2 + 0.005 * math.cos(4.0 * ang)
            y = y_base + t * petal_ext
            flare = 1.0 + 0.08 * t
            ro = r_outer * flare
            ri = r_inner * flare
            ca, sa = math.cos(ang), math.sin(ang)
            o_ring.append(bm.verts.new((ca * ro, y, sa * ro)))
            i_ring.append(bm.verts.new((ca * ri, y, sa * ri)))
        outer_rings.append(o_ring)
        inner_rings.append(i_ring)

    for step in range(3):
        for s in range(segs):
            ns = (s + 1) % segs
            bm.faces.new((outer_rings[step][s], outer_rings[step + 1][s], outer_rings[step + 1][ns], outer_rings[step][ns]))
            bm.faces.new((inner_rings[step][ns], inner_rings[step + 1][ns], inner_rings[step + 1][s], inner_rings[step][s]))
    # Cap front lip & back lip
    for s in range(segs):
        ns = (s + 1) % segs
        bm.faces.new((outer_rings[-1][s], inner_rings[-1][s], inner_rings[-1][ns], outer_rings[-1][ns]))
        bm.faces.new((inner_rings[0][s], outer_rings[0][s], outer_rings[0][ns], inner_rings[0][ns]))
    bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
    mesh = bpy.data.meshes.new(name)
    bm.to_mesh(mesh)
    bm.free()
    obj = bpy.data.objects.new(name, mesh)
    (col or bpy.context.scene.collection).objects.link(obj)
    if mat:
        assign_mat(obj, mat)
    return obj


def add_domed_glass(name, y_center, radius, dome_depth, segs=32, rings_n=6, mat=None, col=None):
    """Creates a real convex domed aspherical front optical glass element facing +Y."""
    bm = bmesh.new()
    center_v = bm.verts.new((0.0, y_center + dome_depth, 0.0))
    rings = []
    for r_i in range(1, rings_n + 1):
        t = r_i / float(rings_n)
        rad = radius * math.sin(t * math.pi * 0.5)
        y = y_center + dome_depth * math.cos(t * math.pi * 0.5)
        ring = []
        for s in range(segs):
            ang = (2.0 * math.pi * s) / segs
            ring.append(bm.verts.new((math.cos(ang) * rad, y, math.sin(ang) * rad)))
        rings.append(ring)
    # Center fan
    for s in range(segs):
        ns = (s + 1) % segs
        bm.faces.new((center_v, rings[0][ns], rings[0][s]))
    for r_i in range(len(rings) - 1):
        for s in range(segs):
            ns = (s + 1) % segs
            bm.faces.new((rings[r_i][s], rings[r_i][ns], rings[r_i + 1][ns], rings[r_i + 1][s]))
    bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
    mesh = bpy.data.meshes.new(name)
    bm.to_mesh(mesh)
    bm.free()
    obj = bpy.data.objects.new(name, mesh)
    (col or bpy.context.scene.collection).objects.link(obj)
    if mat:
        assign_mat(obj, mat)
    return obj


# ==============================================================================
# PROCEDURAL PBR MATERIAL LIBRARY (3 FLAGSHIP FINISHES)
# ==============================================================================
def make_pbr_mat(name, base_color, metallic=0.0, roughness=0.45,
                 noise_scale=0.0, bump_strength=0.0, voronoi_leather=False,
                 brushed_metal=False, emission_color=None, emission_strength=0.0,
                 coat_weight=0.0, optical_glass=False):
    mat = bpy.data.materials.new(name=name)
    mat.use_nodes = True
    nt = mat.node_tree
    nt.nodes.clear()

    out = nt.nodes.new('ShaderNodeOutputMaterial')
    bsdf = nt.nodes.new('ShaderNodeBsdfPrincipled')
    nt.links.new(bsdf.outputs['BSDF'], out.inputs['Surface'])

    bsdf.inputs['Base Color'].default_value = (*base_color, 1.0)
    bsdf.inputs['Metallic'].default_value = metallic
    bsdf.inputs['Roughness'].default_value = roughness
    if 'Coat Weight' in bsdf.inputs:
        bsdf.inputs['Coat Weight'].default_value = coat_weight
        bsdf.inputs['Coat Roughness'].default_value = 0.08

    tex_coord = nt.nodes.new('ShaderNodeTexCoord')

    if voronoi_leather:
        vor = nt.nodes.new('ShaderNodeTexVoronoi')
        vor.inputs['Scale'].default_value = 220.0
        vor.feature = 'F1'
        nt.links.new(tex_coord.outputs['Object'], vor.inputs['Vector'])

        ramp = nt.nodes.new('ShaderNodeValToRGB')
        ramp.color_ramp.elements[0].position = 0.15
        ramp.color_ramp.elements[0].color = (base_color[0] * 0.72, base_color[1] * 0.72, base_color[2] * 0.72, 1.0)
        ramp.color_ramp.elements[1].position = 0.85
        ramp.color_ramp.elements[1].color = (min(1.0, base_color[0] * 1.18), min(1.0, base_color[1] * 1.18), min(1.0, base_color[2] * 1.18), 1.0)
        nt.links.new(vor.outputs['Distance'], ramp.inputs['Fac'])
        nt.links.new(ramp.outputs['Color'], bsdf.inputs['Base Color'])

        bump = nt.nodes.new('ShaderNodeBump')
        bump.inputs['Strength'].default_value = 0.28
        bump.inputs['Distance'].default_value = 0.002
        nt.links.new(vor.outputs['Distance'], bump.inputs['Height'])
        nt.links.new(bump.outputs['Normal'], bsdf.inputs['Normal'])

    elif brushed_metal:
        mapping = nt.nodes.new('ShaderNodeMapping')
        mapping.inputs['Scale'].default_value = (6.0, 6.0, 95.0)
        nt.links.new(tex_coord.outputs['Object'], mapping.inputs['Vector'])

        noise = nt.nodes.new('ShaderNodeTexNoise')
        noise.inputs['Scale'].default_value = 18.0
        noise.inputs['Detail'].default_value = 8.0
        nt.links.new(mapping.outputs['Vector'], noise.inputs['Vector'])

        ramp = nt.nodes.new('ShaderNodeValToRGB')
        ramp.color_ramp.elements[0].position = 0.25
        ramp.color_ramp.elements[0].color = (base_color[0] * 0.86, base_color[1] * 0.86, base_color[2] * 0.86, 1.0)
        ramp.color_ramp.elements[1].position = 0.78
        ramp.color_ramp.elements[1].color = (min(1.0, base_color[0] * 1.12), min(1.0, base_color[1] * 1.12), min(1.0, base_color[2] * 1.12), 1.0)
        nt.links.new(noise.outputs['Fac'], ramp.inputs['Fac'])
        nt.links.new(ramp.outputs['Color'], bsdf.inputs['Base Color'])

        bump = nt.nodes.new('ShaderNodeBump')
        bump.inputs['Strength'].default_value = 0.06
        bump.inputs['Distance'].default_value = 0.001
        nt.links.new(noise.outputs['Fac'], bump.inputs['Height'])
        nt.links.new(bump.outputs['Normal'], bsdf.inputs['Normal'])

    elif optical_glass:
        # Multi-coated emerald / sapphire / magenta AR coating using Layer Weight + Radial Gradient
        lw = nt.nodes.new('ShaderNodeLayerWeight')
        lw.inputs['Blend'].default_value = 0.38
        ramp = nt.nodes.new('ShaderNodeValToRGB')
        ramp.color_ramp.elements[0].position = 0.0
        ramp.color_ramp.elements[0].color = (0.015, 0.045, 0.095, 1.0)   # Deep optical dark center
        e1 = ramp.color_ramp.elements.new(0.38)
        e1.color = (0.04, 0.24, 0.36, 1.0)                               # Sapphire-teal AR ring
        e2 = ramp.color_ramp.elements.new(0.68)
        e2.color = (0.06, 0.42, 0.34, 1.0)                               # Emerald coating
        ramp.color_ramp.elements[1].position = 0.94
        ramp.color_ramp.elements[1].color = (0.28, 0.14, 0.48, 1.0)      # Magenta edge coating
        nt.links.new(lw.outputs['Facing'], ramp.inputs['Fac'])
        nt.links.new(ramp.outputs['Color'], bsdf.inputs['Base Color'])
        bsdf.inputs['Metallic'].default_value = 0.22
        bsdf.inputs['Roughness'].default_value = 0.04
        if 'Coat Weight' in bsdf.inputs:
            bsdf.inputs['Coat Weight'].default_value = 1.0
            bsdf.inputs['Coat Roughness'].default_value = 0.02
        if 'Emission Color' in bsdf.inputs:
            nt.links.new(ramp.outputs['Color'], bsdf.inputs['Emission Color'])
            bsdf.inputs['Emission Strength'].default_value = 0.42

    elif noise_scale > 0.0:
        noise = nt.nodes.new('ShaderNodeTexNoise')
        noise.inputs['Scale'].default_value = noise_scale
        noise.inputs['Detail'].default_value = 6.0
        nt.links.new(tex_coord.outputs['Object'], noise.inputs['Vector'])
        if bump_strength > 0.0:
            bump = nt.nodes.new('ShaderNodeBump')
            bump.inputs['Strength'].default_value = bump_strength
            bump.inputs['Distance'].default_value = 0.0015
            nt.links.new(noise.outputs['Fac'], bump.inputs['Height'])
            nt.links.new(bump.outputs['Normal'], bsdf.inputs['Normal'])

    if emission_color is not None and not optical_glass:
        if 'Emission Color' in bsdf.inputs:
            bsdf.inputs['Emission Color'].default_value = (*emission_color, 1.0)
            bsdf.inputs['Emission Strength'].default_value = emission_strength

    return mat


def create_material_set(style_idx):
    """Creates the complete PBR material dictionary for style 0 (黑银), 1 (复古银黑), or 2 (白钛限定)."""
    if style_idx == 1:  # 复古银黑 (Leica M / Fujifilm X-T5 Silver Top + Deep Black Leatherette + Crimson)
        body_col = (0.045, 0.048, 0.055)
        top_col = (0.76, 0.78, 0.81)
        grip_col = (0.032, 0.035, 0.042)
        accent_col = (0.82, 0.11, 0.10)
        metal_col = (0.80, 0.82, 0.85)
        barrel_col = (0.055, 0.060, 0.070)
        mid_col = (0.14, 0.15, 0.17)
        top_metal = 0.88
    elif style_idx == 2:  # 白钛限定 (Pearl Titanium White + Satin Silver + Champagne Gold)
        body_col = (0.82, 0.84, 0.87)
        top_col = (0.70, 0.72, 0.76)
        grip_col = (0.58, 0.60, 0.65)
        accent_col = (0.85, 0.64, 0.24)
        metal_col = (0.84, 0.86, 0.89)
        barrel_col = (0.76, 0.78, 0.82)
        mid_col = (0.62, 0.65, 0.70)
        top_metal = 0.82
    else:  # 0: 经典黑银 (Sony A1 / Nikon Z8 Matte Graphite + Brushed Gunmetal + G-Master Orange)
        body_col = (0.055, 0.060, 0.072)
        top_col = (0.15, 0.165, 0.19)
        grip_col = (0.036, 0.040, 0.048)
        accent_col = (0.94, 0.42, 0.05)
        metal_col = (0.76, 0.79, 0.84)
        barrel_col = (0.062, 0.068, 0.080)
        mid_col = (0.145, 0.158, 0.182)
        top_metal = 0.78

    return {
        'leather': make_pbr_mat(f'leather_{style_idx}', grip_col, metallic=0.05, roughness=0.58, voronoi_leather=True),
        'chassis': make_pbr_mat(f'chassis_{style_idx}', body_col, metallic=0.45, roughness=0.42, noise_scale=120.0, bump_strength=0.04),
        'top_metal': make_pbr_mat(f'top_{style_idx}', top_col, metallic=top_metal, roughness=0.28, brushed_metal=True, coat_weight=0.25),
        'chrome': make_pbr_mat(f'chrome_{style_idx}', metal_col, metallic=0.95, roughness=0.18, brushed_metal=True, coat_weight=0.3),
        'brass': make_pbr_mat(f'brass_{style_idx}', (0.82, 0.66, 0.26), metallic=0.92, roughness=0.22),
        'accent': make_pbr_mat(f'accent_{style_idx}', accent_col, metallic=0.78, roughness=0.22, coat_weight=0.5),
        'red_dot': make_pbr_mat(f'red_{style_idx}', (0.88, 0.08, 0.08), metallic=0.25, roughness=0.20, coat_weight=0.8),
        'dial': make_pbr_mat(f'dial_{style_idx}', (0.09, 0.10, 0.12), metallic=0.78, roughness=0.30, brushed_metal=True),
        'rubber': make_pbr_mat(f'rubber_{style_idx}', (0.025, 0.028, 0.034), metallic=0.0, roughness=0.78, noise_scale=180.0, bump_strength=0.10),
        'barrel': make_pbr_mat(f'barrel_{style_idx}', barrel_col, metallic=0.62, roughness=0.34, noise_scale=140.0, bump_strength=0.03),
        'mid_barrel': make_pbr_mat(f'mid_{style_idx}', mid_col, metallic=0.72, roughness=0.26, brushed_metal=True),
        'hood': make_pbr_mat(f'hood_{style_idx}', (0.030, 0.033, 0.040), metallic=0.12, roughness=0.62, noise_scale=160.0, bump_strength=0.05),
        'glass': make_pbr_mat(f'glass_{style_idx}', (0.02, 0.08, 0.18), optical_glass=True),
        'lcd_rear': make_pbr_mat(f'lcd_rear_{style_idx}', (0.05, 0.11, 0.19), metallic=0.05, roughness=0.06, coat_weight=1.0,
                                 emission_color=(0.12, 0.24, 0.38), emission_strength=0.55),
        'lcd_top': make_pbr_mat(f'lcd_top_{style_idx}', (0.03, 0.08, 0.11), metallic=0.05, roughness=0.08, coat_weight=1.0,
                                emission_color=(0.10, 0.34, 0.42), emission_strength=0.65),
        'af_green': make_pbr_mat(f'af_green_{style_idx}', (0.12, 0.88, 0.45), metallic=0.0, roughness=0.1,
                                 emission_color=(0.20, 0.95, 0.52), emission_strength=1.4),
    }


def build_camera_parts(mats):
    """Builds the 3 telescoping collections: Body (static), Mid Barrel, Front Barrel + Tulip Hood + Glass."""
    scene = bpy.context.scene
    col_body = bpy.data.collections.new("CameraBody")
    col_mid = bpy.data.collections.new("CameraMid")
    col_front = bpy.data.collections.new("CameraFront")
    scene.collection.children.link(col_body)
    scene.collection.children.link(col_mid)
    scene.collection.children.link(col_front)

    rot_y90 = (math.pi * 0.5, 0.0, 0.0)  # Align cylinder Z-axis along +Y (lens forward)

    # ==========================================================================
    # PART 0: STATIC CHASSIS + ERGONOMIC GRIP + EVF + DIALS + BASE LENS BARREL
    # ==========================================================================
    # 1. Main beveled chassis body (leatherette wrap + upper/lower CNC alloy plates)
    add_bevel_box("ChassisCore", (0.398, 0.162, 0.168), loc=(0.0, -0.006, -0.012), bevel_w=0.014, bevel_seg=4, mat=mats['leather'], col=col_body)
    # Brushed CNC top deck plate (chamfered)
    add_bevel_box("TopDeck", (0.404, 0.166, 0.048), loc=(0.0, -0.006, 0.094), bevel_w=0.010, bevel_seg=3, mat=mats['top_metal'], col=col_body)
    # Bottom magnesium baseplate + tripod mount socket
    add_bevel_box("BottomPlate", (0.402, 0.164, 0.026), loc=(0.0, -0.006, -0.108), bevel_w=0.007, bevel_seg=2, mat=mats['top_metal'], col=col_body)
    add_cylinder("TripodSocket", 0.026, 0.026, 0.006, segs=24, loc=(0.0, 0.0, -0.122), bevel_w=0.001, mat=mats['chrome'], col=col_body)
    add_cylinder("TripodThread", 0.011, 0.011, 0.007, segs=16, loc=(0.0, 0.0, -0.123), bevel_w=0.0, mat=mats['brass'], col=col_body)

    # 2. Sculpted organic ergonomic right-hand grip (+X) + rear thumb rest
    add_sculpted_grip("ErgoGrip", mat=mats['leather'], col=col_body)
    add_bevel_box("ThumbRest", (0.092, 0.024, 0.022), loc=(0.145, -0.092, 0.068), rot=(0.0, 0.0, -0.12), bevel_w=0.006, bevel_seg=3, mat=mats['rubber'], col=col_body)

    # 3. Slanted shutter deck + front knurled command dial + shutter collar + concave button + REC + Top OLED
    add_bevel_box("ShutterDeck", (0.096, 0.088, 0.036), loc=(0.162, 0.068, 0.094), rot=(-0.28, 0.0, 0.0), bevel_w=0.008, bevel_seg=3, mat=mats['top_metal'], col=col_body)
    add_knurled_dial("FrontCmdDial", 0.025, 0.012, teeth=22, tooth_depth=0.0018, loc=(0.166, 0.124, 0.060), rot=(math.pi * 0.44, 0.0, 0.0), mat=mats['dial'], col=col_body)
    add_cylinder("ShutterCollar", 0.026, 0.022, 0.014, segs=28, loc=(0.164, 0.072, 0.118), rot=(-0.26, 0.0, 0.0), bevel_w=0.002, mat=mats['chrome'], col=col_body)
    add_cylinder("ShutterButton", 0.017, 0.016, 0.016, segs=28, loc=(0.164, 0.074, 0.128), rot=(-0.26, 0.0, 0.0), bevel_w=0.003, mat=mats['accent'], col=col_body)
    add_cylinder("RecButton", 0.010, 0.010, 0.010, segs=20, loc=(0.114, 0.012, 0.121), bevel_w=0.002, mat=mats['red_dot'], col=col_body)
    add_cylinder("C1Button", 0.009, 0.009, 0.008, segs=18, loc=(0.114, 0.042, 0.120), bevel_w=0.0015, mat=mats['dial'], col=col_body)
    # Top Shoulder OLED Status Display
    add_bevel_box("TopOledBezel", (0.084, 0.056, 0.008), loc=(0.136, -0.042, 0.118), bevel_w=0.002, bevel_seg=2, mat=mats['chassis'], col=col_body)
    add_bevel_box("TopOledGlass", (0.074, 0.046, 0.004), loc=(0.136, -0.042, 0.122), bevel_w=0.001, bevel_seg=1, mat=mats['lcd_top'], col=col_body)

    # 4. Sculpted Chamfered Pentaprism EVF + Hot Shoe + Brass Contacts + Rubber Eyecup + Coated Optic
    add_pentaprism_evf("EvfPentaprism", mat=mats['top_metal'], col=col_body)
    # Hot shoe bracket rails + center brass contacts
    add_bevel_box("HotShoeBase", (0.072, 0.068, 0.008), loc=(0.0, -0.016, 0.200), bevel_w=0.0015, bevel_seg=2, mat=mats['chrome'], col=col_body)
    add_bevel_box("HotShoeRailL", (0.012, 0.066, 0.012), loc=(-0.030, -0.016, 0.207), bevel_w=0.0015, bevel_seg=2, mat=mats['chrome'], col=col_body)
    add_bevel_box("HotShoeRailR", (0.012, 0.066, 0.012), loc=(0.030, -0.016, 0.207), bevel_w=0.0015, bevel_seg=2, mat=mats['chrome'], col=col_body)
    add_bevel_box("HotShoeInsert", (0.042, 0.046, 0.005), loc=(0.0, -0.014, 0.205), bevel_w=0.001, bevel_seg=1, mat=mats['chassis'], col=col_body)
    add_cylinder("HotShoePinCenter", 0.006, 0.006, 0.005, segs=16, loc=(0.0, -0.012, 0.208), bevel_w=0.001, mat=mats['brass'], col=col_body)
    # Rear EVF Rubber Eyecup (4-sided contoured frame + recessed glass optic)
    add_bevel_box("EyecupOuter", (0.104, 0.036, 0.062), loc=(0.0, -0.108, 0.152), bevel_w=0.008, bevel_seg=3, mat=mats['rubber'], col=col_body)
    add_bevel_box("EyecupGlass", (0.064, 0.008, 0.038), loc=(0.0, -0.124, 0.152), bevel_w=0.002, bevel_seg=1, mat=mats['glass'], col=col_body)

    # 5. Twin Machined Knurled Top Control Dials (Mode Dial on -X, EV Dial on +X rear)
    add_knurled_dial("ModeDial", 0.042, 0.030, teeth=30, tooth_depth=0.0022, loc=(-0.142, -0.014, 0.131), mat=mats['dial'], col=col_body)
    add_cylinder("ModeDialLock", 0.014, 0.014, 0.008, segs=20, loc=(-0.142, -0.014, 0.149), bevel_w=0.0015, mat=mats['chrome'], col=col_body)
    add_knurled_dial("EvDial", 0.026, 0.022, teeth=24, tooth_depth=0.0018, loc=(0.184, -0.050, 0.127), mat=mats['dial'], col=col_body)
    add_knurled_dial("RearCmdDial", 0.024, 0.012, teeth=22, tooth_depth=0.0018, loc=(0.152, -0.088, 0.098), rot=(math.pi * 0.5, 0.0, 0.0), mat=mats['dial'], col=col_body)

    # 6. Rear Articulating LCD Monitor + Tactile Control Cluster (-Y face)
    add_bevel_box("RearLcdFrame", (0.258, 0.018, 0.158), loc=(-0.044, -0.092, -0.014), bevel_w=0.004, bevel_seg=2, mat=mats['chassis'], col=col_body)
    add_bevel_box("RearLcdScreen", (0.236, 0.006, 0.136), loc=(-0.044, -0.100, -0.014), bevel_w=0.001, bevel_seg=1, mat=mats['lcd_rear'], col=col_body)
    # Crisp glowing green AF focus box on rear LCD
    add_bevel_box("LcdAfTop", (0.044, 0.003, 0.004), loc=(-0.044, -0.1035, 0.004), bevel_w=0.0, mat=mats['af_green'], col=col_body)
    add_bevel_box("LcdAfBot", (0.044, 0.003, 0.004), loc=(-0.044, -0.1035, -0.032), bevel_w=0.0, mat=mats['af_green'], col=col_body)
    add_bevel_box("LcdAfL", (0.004, 0.003, 0.040), loc=(-0.064, -0.1035, -0.014), bevel_w=0.0, mat=mats['af_green'], col=col_body)
    add_bevel_box("LcdAfR", (0.004, 0.003, 0.040), loc=(-0.024, -0.1035, -0.014), bevel_w=0.0, mat=mats['af_green'], col=col_body)
    # Rear D-pad control wheel + joystick + micro buttons on +X rear
    add_knurled_dial("RearDpad", 0.034, 0.009, teeth=24, tooth_depth=0.0014, loc=(0.138, -0.091, -0.046), rot=(math.pi * 0.5, 0.0, 0.0), mat=mats['dial'], col=col_body)
    add_cylinder("RearDpadCenter", 0.013, 0.013, 0.011, segs=20, loc=(0.138, -0.092, -0.046), rot=rot_y90, bevel_w=0.0015, mat=mats['chassis'], col=col_body)
    add_cylinder("AfJoystick", 0.010, 0.012, 0.014, segs=18, loc=(0.128, -0.093, 0.022), rot=rot_y90, bevel_w=0.002, mat=mats['dial'], col=col_body)
    for bi, (bx, bz) in enumerate([(0.104, 0.048), (0.164, 0.022), (0.106, -0.014), (0.106, -0.080), (0.168, -0.080)]):
        add_cylinder(f"RearBtn{bi}", 0.0085, 0.0085, 0.008, segs=16, loc=(bx, -0.090, bz), rot=rot_y90, bevel_w=0.0015, mat=mats['dial'], col=col_body)

    # 7. Metallic Strap Lugs & Split Rings (+X and -X sides)
    for side, sname in [(-1.0, "L"), (1.0, "R")]:
        add_bevel_box(f"StrapLug{sname}", (0.024, 0.042, 0.024), loc=(side * 0.212, -0.004, 0.050), bevel_w=0.004, bevel_seg=2, mat=mats['chrome'], col=col_body)
        add_cylinder(f"StrapPin{sname}", 0.009, 0.009, 0.028, segs=16, loc=(side * 0.218, -0.004, 0.050), rot=(0.0, math.pi * 0.5, 0.0), bevel_w=0.0015, mat=mats['chrome'], col=col_body)

    # 8. Front Bayonet Mount Flange + Alignment Dot + Lens Release + Fixed Base Lens Barrel
    add_cylinder("BayonetBase", 0.114, 0.110, 0.022, segs=36, loc=(0.0, 0.086, -0.008), rot=rot_y90, bevel_w=0.003, mat=mats['chrome'], col=col_body)
    add_cylinder("LensReleaseBtn", 0.013, 0.012, 0.012, segs=18, loc=(-0.122, 0.080, -0.036), rot=rot_y90, bevel_w=0.002, mat=mats['dial'], col=col_body)
    add_cylinder("AfAssistLed", 0.008, 0.008, 0.008, segs=16, loc=(0.112, 0.080, 0.058), rot=rot_y90, bevel_w=0.002, mat=mats['accent'], col=col_body)
    # Signature Anodized Accent Ring (G-Master Orange / Leica Red / Champagne Gold)
    add_cylinder("AccentRing", 0.106, 0.106, 0.018, segs=36, loc=(0.0, 0.106, -0.008), rot=rot_y90, bevel_w=0.0015, mat=mats['accent'], col=col_body)
    # Rear Control Barrel
    add_cylinder("BaseBarrelRear", 0.103, 0.101, 0.098, segs=36, loc=(0.0, 0.164, -0.008), rot=rot_y90, bevel_w=0.0025, mat=mats['barrel'], col=col_body)
    # Tactile 36-rib rubber focus/zoom ring
    add_ribbed_lens_ring("ZoomGripRibs", 0.102, 0.107, 0.062, ribs=36, loc=(0.0, 0.166, -0.008), mat=mats['rubber'], col=col_body)
    # AF/MF slide switch housing on left side of lens barrel (-X)
    add_bevel_box("AfSwitchPad", (0.014, 0.044, 0.026), loc=(-0.102, 0.132, 0.004), bevel_w=0.003, bevel_seg=2, mat=mats['chassis'], col=col_body)
    add_bevel_box("AfSwitchKnob", (0.010, 0.016, 0.014), loc=(-0.109, 0.138, 0.004), bevel_w=0.002, bevel_seg=2, mat=mats['chrome'], col=col_body)
    # Red alignment dot on lens barrel
    add_cylinder("LensAlignDot", 0.0055, 0.0055, 0.006, segs=14, loc=(0.0, 0.120, 0.096), bevel_w=0.001, mat=mats['red_dot'], col=col_body)

    # ==========================================================================
    # PART 1: TELESCOPING MID BARREL (slides +Y in Blender / +Z in MC)
    # ==========================================================================
    add_cylinder("MidBarrel", 0.088, 0.086, 0.150, segs=36, loc=(0.0, 0.210, -0.008), rot=rot_y90, bevel_w=0.002, mat=mats['mid_barrel'], col=col_mid)
    add_cylinder("MidTrimRing", 0.089, 0.089, 0.012, segs=36, loc=(0.0, 0.278, -0.008), rot=rot_y90, bevel_w=0.0015, mat=mats['chrome'], col=col_mid)

    # ==========================================================================
    # PART 2: FRONT FOCUS BARREL + CURVED 4-PETAL TULIP HOOD + DOMED GLASS
    # ==========================================================================
    add_cylinder("FrontBarrel", 0.079, 0.084, 0.135, segs=36, loc=(0.0, 0.270, -0.008), rot=rot_y90, bevel_w=0.0025, mat=mats['barrel'], col=col_front)
    add_ribbed_lens_ring("FrontFocusRibs", 0.081, 0.0855, 0.040, ribs=32, loc=(0.0, 0.296, -0.008), mat=mats['rubber'], col=col_front)
    # Recessed black aperture baffle behind the glass
    add_cylinder("ApertureBaffle", 0.072, 0.068, 0.014, segs=32, loc=(0.0, 0.326, -0.008), rot=rot_y90, bevel_w=0.001, mat=mats['rubber'], col=col_front)
    # Real Convex Domed Multi-Coated Sapphire Front Glass Element!
    glass_obj = add_domed_glass("FrontSapphireGlass", y_center=0.328, radius=0.068, dome_depth=0.016, segs=36, rings_n=7, mat=mats['glass'], col=col_front)
    glass_obj.location = Vector((0.0, 0.0, -0.008))
    # True Curved 4-Petal Sculpted Tulip Lens Hood!
    hood_obj = add_tulip_lens_hood("TulipLensHood", y_base=0.328, r_inner=0.077, r_outer=0.086, segs=48, mat=mats['hood'], col=col_front)
    hood_obj.location = Vector((0.0, 0.0, -0.008))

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
    set_smooth_weighted(joined, angle_deg=38.0)
    return joined


def setup_studio_lighting():
    """Balanced 360-degree studio softbox lighting for crisp Cycles PBR baking & beauty render."""
    scene = bpy.context.scene
    scene.render.engine = 'CYCLES'
    scene.cycles.device = 'CPU'
    scene.cycles.samples = 40
    scene.cycles.use_denoising = True
    scene.cycles.max_bounces = 4
    scene.cycles.diffuse_bounces = 2
    scene.cycles.glossy_bounces = 2

    world = bpy.data.worlds.new("StudioWorld")
    scene.world = world
    world.use_nodes = True
    nt = world.node_tree
    bg = nt.nodes.get("Background")
    if bg:
        bg.inputs['Color'].default_value = (0.34, 0.37, 0.43, 1.0)
        bg.inputs['Strength'].default_value = 0.95

    lights = [
        ("KeyLight", (0.85, 1.10, 0.95), (1.0, 0.97, 0.92), 55.0, 0.85),
        ("FillLight", (-1.05, 0.70, 0.55), (0.82, 0.90, 1.0), 34.0, 1.05),
        ("RimLight", (-0.50, -1.15, 0.85), (1.0, 0.94, 0.86), 42.0, 0.90),
        ("TopSoftbox", (0.0, 0.15, 1.35), (0.96, 0.98, 1.0), 38.0, 1.15),
        ("BottomBounce", (0.0, 0.30, -1.10), (0.75, 0.80, 0.88), 18.0, 1.20),
    ]
    for name, loc, col, energy, size in lights:
        ld = bpy.data.lights.new(name=name, type='AREA')
        ld.energy = energy
        ld.color = col
        ld.size = size
        lo = bpy.data.objects.new(name=name, object_data=ld)
        lo.location = Vector(loc)
        direction = Vector((0.0, 0.12, 0.02)) - lo.location
        lo.rotation_euler = direction.to_track_quat('-Z', 'Y').to_euler()
        scene.collection.objects.link(lo)


def unwrap_shared_uv(objs):
    """Unwraps all 3 camera parts together onto a single non-overlapping 0..1 UV atlas."""
    bpy.ops.object.select_all(action='DESELECT')
    for o in objs:
        o.select_set(True)
    bpy.context.view_layer.objects.active = objs[0]
    bpy.ops.object.mode_set(mode='EDIT')
    bpy.ops.mesh.select_all(action='SELECT')
    bpy.ops.uv.smart_project(angle_limit=math.radians(60.0), island_margin=0.008, area_weight=1.0, correct_aspect=True, scale_to_bounds=True)
    bpy.ops.object.mode_set(mode='OBJECT')


def bake_style_atlas(objs, style_idx, out_png_path, tex_size=1024):
    """Bakes full Cycles PBR (Diffuse + Glossy + AO + Emission) into a crisp 1024x1024 PNG."""
    img = bpy.data.images.new(name=f"BakeAtlas_{style_idx}", width=tex_size, height=tex_size, alpha=False)
    img.colorspace_settings.name = 'sRGB'

    # Attach an active Image Texture bake target node to every material on objs
    used_mats = set()
    for o in objs:
        for slot in o.material_slots:
            if slot.material:
                used_mats.add(slot.material)

    created_nodes = []
    for mat in used_mats:
        nt = mat.node_tree
        for n in nt.nodes:
            n.select = False
        tex_node = nt.nodes.new('ShaderNodeTexImage')
        tex_node.image = img
        tex_node.select = True
        nt.nodes.active = tex_node
        created_nodes.append((nt, tex_node))

    bpy.ops.object.select_all(action='DESELECT')
    for o in objs:
        o.select_set(True)
    bpy.context.view_layer.objects.active = objs[0]

    scene = bpy.context.scene
    scene.cycles.bake_type = 'COMBINED'
    scene.render.bake.use_pass_direct = True
    scene.render.bake.use_pass_indirect = True
    scene.render.bake.use_pass_diffuse = True
    scene.render.bake.use_pass_glossy = True
    scene.render.bake.use_pass_transmission = False
    scene.render.bake.use_pass_emit = True
    scene.render.bake.margin = 4
    scene.render.bake.use_clear = True

    print(f"[Blender] Baking 1024x1024 Cycles PBR atlas for style {style_idx}...")
    bpy.ops.object.bake(type='COMBINED')

    img.filepath_raw = out_png_path
    img.file_format = 'PNG'
    img.save()
    print(f"[Blender] Saved baked texture: {out_png_path}")

    # Clean up temporary bake nodes
    for nt, node in created_nodes:
        nt.nodes.remove(node)
    bpy.data.images.remove(img)


def swap_materials(objs, old_mats, new_mats):
    old_by_mat = {v: k for k, v in old_mats.items()}
    for o in objs:
        for slot in o.material_slots:
            key = old_by_mat.get(slot.material)
            if key is not None:
                slot.material = new_mats[key]


def export_mc_obj(obj, filepath):
    """
    Exports mesh to clean OBJ in exact Minecraft right-handed space:
      Blender (bx, by, bz) -> Minecraft (mcX = -bx, mcY = bz, mcZ = by)
      Determinant = +1 (exact proper rotation, preserves CCW outward face normals!).
      Also flips V -> 1.0 - V? Keep standard OBJ V (loader flips 1.0 - v for OpenGL/MC).
    """
    depsgraph = bpy.context.evaluated_depsgraph_get()
    eval_obj = obj.evaluated_get(depsgraph)
    mesh = eval_obj.to_mesh()
    mesh.calc_loop_triangles()

    uv_layer = mesh.uv_layers.active.data if mesh.uv_layers.active else None

    with open(filepath, "w", encoding="utf-8", newline="\n") as f:
        f.write(f"# Flagship Mirrorless Camera Part: {obj.name}\n")
        for v in mesh.vertices:
            bx, by, bz = v.co.x, v.co.y, v.co.z
            f.write(f"v {-bx:.5f} {bz:.5f} {by:.5f}\n")
        if uv_layer is not None:
            for loop in mesh.loops:
                uv = uv_layer[loop.index].uv
                f.write(f"vt {uv.x:.5f} {uv.y:.5f}\n")
        for poly in mesh.polygons:
            if poly.use_smooth:
                for li in poly.loop_indices:
                    vn = mesh.vertices[mesh.loops[li].vertex_index].normal
                    f.write(f"vn {-vn.x:.5f} {vn.z:.5f} {vn.y:.5f}\n")
            else:
                fn = poly.normal
                for _ in poly.loop_indices:
                    f.write(f"vn {-fn.x:.5f} {fn.z:.5f} {fn.y:.5f}\n")

        # Write faces (polygons split cleanly into quads / triangles)
        vn_cursor = 1
        for poly in mesh.polygons:
            lids = list(poly.loop_indices)
            n = len(lids)
            if n == 3 or n == 4:
                toks = []
                for k, li in enumerate(lids):
                    vi = mesh.loops[li].vertex_index + 1
                    ti = li + 1
                    ni = vn_cursor + k
                    toks.append(f"{vi}/{ti}/{ni}")
                f.write("f " + " ".join(toks) + "\n")
            else:
                # Fan triangulate ngons (rare)
                for k in range(1, n - 1):
                    tri = [0, k, k + 1]
                    toks = []
                    for idx in tri:
                        li = lids[idx]
                        vi = mesh.loops[li].vertex_index + 1
                        ti = li + 1
                        ni = vn_cursor + idx
                        toks.append(f"{vi}/{ti}/{ni}")
                    f.write("f " + " ".join(toks) + "\n")
            vn_cursor += n

    eval_obj.to_mesh_clear()
    print(f"[Blender] Exported OBJ: {filepath} ({len(obj.data.polygons)} polys)")


def render_studio_preview(out_path):
    scene = bpy.context.scene
    cam_data = bpy.data.cameras.new("PreviewCam")
    cam_data.lens = 68.0
    cam_obj = bpy.data.objects.new("PreviewCam", cam_data)
    cam_obj.location = Vector((0.58, 0.72, 0.34))
    direction = Vector((0.0, 0.11, 0.02)) - cam_obj.location
    cam_obj.rotation_euler = direction.to_track_quat('-Z', 'Y').to_euler()
    scene.collection.objects.link(cam_obj)
    scene.camera = cam_obj

    scene.render.resolution_x = 960
    scene.render.resolution_y = 640
    scene.render.resolution_percentage = 100
    scene.render.image_settings.file_format = 'PNG'
    scene.render.filepath = out_path
    scene.cycles.samples = 48
    print(f"[Blender] Rendering studio preview to {out_path}...")
    bpy.ops.render.render(write_still=True)


def main():
    clear_scene()
    setup_studio_lighting()

    mats0 = create_material_set(0)
    col_body, col_mid, col_front = build_camera_parts(mats0)

    obj_body = join_collection(col_body, "CameraBody")
    obj_mid = join_collection(col_mid, "CameraMid")
    obj_front = join_collection(col_front, "CameraFront")
    all_parts = [obj_body, obj_mid, obj_front]

    unwrap_shared_uv(all_parts)

    # Save .blend file for future tweaking
    bpy.ops.wm.save_as_mainfile(filepath=BLEND_OUT)
    print(f"[Blender] Saved source .blend: {BLEND_OUT}")

    # Render hero studio preview of style 0 (黑银)
    render_studio_preview(PREVIEW_OUT)

    # Export 3 telescoping OBJ meshes
    export_mc_obj(obj_body, os.path.join(OUT_DIR, "camera_body.obj"))
    export_mc_obj(obj_mid, os.path.join(OUT_DIR, "camera_mid.obj"))
    export_mc_obj(obj_front, os.path.join(OUT_DIR, "camera_front.obj"))

    # Bake 1024x1024 PBR textures for all 3 flagship finishes!
    bake_style_atlas(all_parts, 0, os.path.join(OUT_DIR, "camera_style_0.png"), tex_size=1024)

    mats1 = create_material_set(1)
    swap_materials(all_parts, mats0, mats1)
    bake_style_atlas(all_parts, 1, os.path.join(OUT_DIR, "camera_style_1.png"), tex_size=1024)

    mats2 = create_material_set(2)
    swap_materials(all_parts, mats1, mats2)
    bake_style_atlas(all_parts, 2, os.path.join(OUT_DIR, "camera_style_2.png"), tex_size=1024)

    print("[Blender] ALL DONE! 3 OBJ meshes + 3 baked 1024x1024 PBR atlases ready!")


if __name__ == "__main__":
    main()
