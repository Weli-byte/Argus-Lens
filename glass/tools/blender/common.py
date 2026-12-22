"""Argus Glass Blender yardımcıları (Blender 5.3, Cycles). Yalnızca `blender -b -P ...` içinden çalışır.

Model yaklaşımı: 2B işaretli uzaklık alanı (SDF) -> yumuşak birleşim (asetat gibi organik geçişler) ->
marching squares ile kontur -> 2B Blender eğrisi (içteki konturlar delik olur) -> kalınlık + yuvarlatılmış kenar.
Böylece çerçeve ve saplar temiz topolojili, kenarları yumuşak, gerçek gözlük gibi döküm görünümlü olur.
Birimler metre.
"""
from __future__ import annotations

import math
import os
import sys
import urllib.request
from pathlib import Path

import bpy
import numpy as np

HERE = Path(__file__).resolve().parent
CACHE = HERE / "cache"
HDRI_DIR = HERE / "hdri"


def args_after_dashes() -> list[str]:
    return sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else []


def reset() -> None:
    bpy.ops.wm.read_factory_settings(use_empty=True)
    s = bpy.context.scene
    s.unit_settings.system = "METRIC"
    s.unit_settings.scale_length = 1.0


# ---------------------------------------------------------------- SDF ---------

def sd_round_box(px, py, cx, cy, hw, hh, r_top, r_bot, taper=0.0):
    """Yuvarlatılmış dikdörtgen; üst/alt köşe yarıçapı farklı, `taper` > 0 ise üst kenar daha geniş."""
    x = px - cx
    y = py - cy
    x = x / (1.0 + taper * np.clip(y / hh, -1, 1))
    r = np.where(y > 0, r_top, r_bot)
    qx = np.abs(x) - hw + r
    qy = np.abs(y) - hh + r
    out = np.hypot(np.maximum(qx, 0), np.maximum(qy, 0))
    return out + np.minimum(np.maximum(qx, qy), 0) - r


def sd_capsule(px, py, ax, ay, bx, by, ra, rb):
    """Uçları farklı yarıçaplı kapsül (konik çubuk)."""
    pax, pay = px - ax, py - ay
    bax, bay = bx - ax, by - ay
    h = np.clip((pax * bax + pay * bay) / (bax * bax + bay * bay), 0, 1)
    return np.hypot(pax - bax * h, pay - bay * h) - (ra + (rb - ra) * h)


def smin(a, b, k):
    """Polinom yumuşak minimum: iki şekil arasında dökümdeki gibi kavisli geçiş."""
    h = np.clip(0.5 + 0.5 * (b - a) / k, 0, 1)
    return b * (1 - h) + a * h - k * h * (1 - h)


def grid(xmin, xmax, ymin, ymax, step):
    xs = np.arange(xmin, xmax + step, step)
    ys = np.arange(ymin, ymax + step, step)
    gx, gy = np.meshgrid(xs, ys)
    return xs, ys, gx, gy


def contours(field, xs, ys, level=0.0):
    """Marching squares: `field == level` konturları; kapalı döngüler (x, y) listesi olarak."""
    f = field - level
    ny, nx = f.shape
    segs = {}

    def interp(p1, p2, v1, v2):
        t = v1 / (v1 - v2)
        return (p1[0] + (p2[0] - p1[0]) * t, p1[1] + (p2[1] - p1[1]) * t)

    edges_of = {
        1: [(3, 0)], 2: [(0, 1)], 3: [(3, 1)], 4: [(1, 2)], 5: [(3, 0), (1, 2)], 6: [(0, 2)], 7: [(3, 2)],
        8: [(2, 3)], 9: [(2, 0)], 10: [(0, 1), (2, 3)], 11: [(2, 1)], 12: [(1, 3)], 13: [(1, 0)], 14: [(0, 3)],
    }
    inside = f < 0
    for j in range(ny - 1):
        for i in range(nx - 1):
            c = (inside[j, i] * 1) | (inside[j, i + 1] * 2) | (inside[j + 1, i + 1] * 4) | (inside[j + 1, i] * 8)
            if c == 0 or c == 15:
                continue
            P = [(xs[i], ys[j]), (xs[i + 1], ys[j]), (xs[i + 1], ys[j + 1]), (xs[i], ys[j + 1])]
            V = [f[j, i], f[j, i + 1], f[j + 1, i + 1], f[j + 1, i]]
            E = {0: (0, 1), 1: (1, 2), 2: (2, 3), 3: (3, 0)}
            for ea, eb in edges_of[c]:
                ka = (i, j, ea)
                kb = (i, j, eb)
                pa = interp(P[E[ea][0]], P[E[ea][1]], V[E[ea][0]], V[E[ea][1]])
                pb = interp(P[E[eb][0]], P[E[eb][1]], V[E[eb][0]], V[E[eb][1]])
                segs[_edge_key(ka)] = segs.get(_edge_key(ka), []) + [(_edge_key(kb), pa, pb)]
    # Segmentleri yönsüz komşuluk grafiğiyle zincirle (her kenar noktası tam iki segmente aittir)
    adj, pts = {}, {}
    for ka, lst in segs.items():
        for kb, pa, pb in lst:
            adj.setdefault(ka, []).append(kb)
            adj.setdefault(kb, []).append(ka)
            pts[ka], pts[kb] = pa, pb
    loops, seen = [], set()
    for start in adj:
        if start in seen:
            continue
        loop, prev, k = [], None, start
        while True:
            seen.add(k)
            loop.append(pts[k])
            nbrs = [n for n in adj[k] if n != prev]
            nxt = next((n for n in nbrs if n not in seen), None)
            if nxt is None:
                break
            prev, k = k, nxt
        if len(loop) > 8:
            loops.append(loop)
    return loops


def _edge_key(k):
    i, j, e = k
    # Komşu hücreler aynı kenarı paylaşır: kanonik anahtar
    if e == 0:
        return ("h", i, j)
    if e == 2:
        return ("h", i, j + 1)
    if e == 3:
        return ("v", i, j)
    return ("v", i + 1, j)


def resample(loop, n):
    """Döngüyü eşit aralıklı n noktaya indir ve hafif yumuşat (merdiven izi kalmasın)."""
    p = np.array(loop + [loop[0]])
    d = np.r_[0, np.cumsum(np.hypot(*np.diff(p, axis=0).T))]
    t = np.linspace(0, d[-1], n, endpoint=False)
    q = np.c_[np.interp(t, d, p[:, 0]), np.interp(t, d, p[:, 1])]
    for _ in range(3):
        q = 0.5 * q + 0.25 * (np.roll(q, 1, 0) + np.roll(q, -1, 0))
    return q


def loop_area(q):
    x, y = q[:, 0], q[:, 1]
    return 0.5 * np.sum(x * np.roll(y, -1) - np.roll(x, -1) * y)


# --------------------------------------------------------- Geometri ----------

def curve_object(name, loops, extrude, bevel_depth, bevel_res=6, plane="XZ"):
    """2B dolu eğri: dış döngü + delikler. `plane` döngünün hangi düzlemde durduğu (XZ: ön görünüş, YZ: yan)."""
    cu = bpy.data.curves.new(name, "CURVE")
    cu.dimensions = "2D"
    cu.fill_mode = "BOTH"
    cu.extrude = extrude
    cu.bevel_depth = bevel_depth
    cu.bevel_resolution = bevel_res
    cu.resolution_u = 1
    for q in loops:
        sp = cu.splines.new("POLY")
        sp.points.add(len(q) - 1)
        for k, (a, b) in enumerate(q):
            sp.points[k].co = (a, b, 0, 1)
        sp.use_cyclic_u = True
    ob = bpy.data.objects.new(name, cu)
    bpy.context.collection.objects.link(ob)
    if plane == "XZ":
        ob.rotation_euler = (math.radians(90), 0, 0)
    elif plane == "YZ":
        ob.rotation_euler = (math.radians(90), 0, math.radians(90))
    return to_mesh(ob)


def to_mesh(ob):
    bpy.ops.object.select_all(action="DESELECT")
    ob.select_set(True)
    bpy.context.view_layer.objects.active = ob
    bpy.ops.object.convert(target="MESH")
    bpy.ops.object.transform_apply(location=False, rotation=True, scale=True)
    return bpy.context.view_layer.objects.active


def smooth(ob, angle=40):
    bpy.ops.object.select_all(action="DESELECT")
    ob.select_set(True)
    bpy.context.view_layer.objects.active = ob
    try:
        bpy.ops.object.shade_auto_smooth(angle=math.radians(angle))
    except Exception:
        bpy.ops.object.shade_smooth()
    mod = ob.modifiers.new("Ağırlıklı normal", "WEIGHTED_NORMAL")
    mod.keep_sharp = True


def warp(ob, fn):
    """Köşe noktalarını fonksiyonla dönüştür (ör. çerçevenin yüze doğru kavisi)."""
    for v in ob.data.vertices:
        v.co = fn(v.co.copy())
    ob.data.update()


def cylinder(name, r, depth, loc, rot=(0, 0, 0), verts=64, bevel=0.0):
    bpy.ops.mesh.primitive_cylinder_add(vertices=verts, radius=r, depth=depth, location=loc, rotation=rot)
    ob = bpy.context.active_object
    ob.name = name
    if bevel > 0:
        m = ob.modifiers.new("Pah", "BEVEL")
        m.width = bevel
        m.segments = 4
        m.limit_method = "ANGLE"
    bpy.ops.object.shade_smooth()
    return ob


def apply_modifiers(ob):
    bpy.ops.object.select_all(action="DESELECT")
    ob.select_set(True)
    bpy.context.view_layer.objects.active = ob
    for m in list(ob.modifiers):
        bpy.ops.object.modifier_apply(modifier=m.name)


# ---------------------------------------------------------- Malzeme ----------

def principled(name, **inp):
    m = bpy.data.materials.new(name)
    m.use_nodes = True
    p = m.node_tree.nodes["Principled BSDF"]
    for k, v in inp.items():
        p.inputs[k].default_value = v
    return m


def node(m, kind, loc=(0, 0), **props):
    n = m.node_tree.nodes.new(kind)
    n.location = loc
    for k, v in props.items():
        setattr(n, k, v)
    return n


def link(m, a, b):
    m.node_tree.links.new(a, b)


def assign(ob, mat):
    ob.data.materials.clear()
    ob.data.materials.append(mat)


# ------------------------------------------------------------- Render --------

def cycles(samples=256, w=1920, h=1080):
    s = bpy.context.scene
    s.render.engine = "CYCLES"
    prefs = bpy.context.preferences.addons["cycles"].preferences
    for t in ("OPTIX", "CUDA"):
        try:
            prefs.compute_device_type = t
            prefs.get_devices()
            for d in prefs.devices:
                d.use = d.type == t
            s.cycles.device = "GPU"
            break
        except Exception:
            continue
    s.cycles.samples = samples
    s.cycles.use_denoising = True
    s.render.resolution_x = w
    s.render.resolution_y = h
    s.view_settings.view_transform = "AgX"
    s.view_settings.look = "AgX - Medium High Contrast"


def hdri(name="studio_small_09_2k.hdr", strength=1.0):
    """CC0 Poly Haven stüdyo ışığı; yoksa indirilir (depoya girmez, .gitignore)."""
    HDRI_DIR.mkdir(exist_ok=True)
    path = HDRI_DIR / name
    if not path.exists():
        url = f"https://dl.polyhaven.org/file/ph-assets/HDRIs/hdr/2k/{name}"
        tmp = path.with_suffix(".part")  # yarıda kalan indirme bozuk dosya bırakmasın
        urllib.request.urlretrieve(url, tmp)
        tmp.replace(path)
    w = bpy.data.worlds.new("Dünya")
    bpy.context.scene.world = w
    w.use_nodes = True
    nt = w.node_tree
    env = nt.nodes.new("ShaderNodeTexEnvironment")
    env.image = bpy.data.images.load(str(path))
    bg = nt.nodes["Background"]
    bg.inputs["Strength"].default_value = strength
    nt.links.new(env.outputs["Color"], bg.inputs["Color"])
    return w


def bake_basecolor(ob, mat, size=2048, name=None, unwrap=True):
    """Prosedürel taban rengini görüntüye fırınlar ve glTF için malzemeyi görüntüye bağlar."""
    s = bpy.context.scene
    s.render.engine = "CYCLES"
    s.cycles.samples = 16
    img = bpy.data.images.new(name or f"{ob.name}_renk", size, size)
    tex = node(mat, "ShaderNodeTexImage", (-300, -400), image=img)
    mat.node_tree.nodes.active = tex
    bpy.ops.object.select_all(action="DESELECT")
    ob.select_set(True)
    bpy.context.view_layer.objects.active = ob
    if unwrap:
        bpy.ops.object.mode_set(mode="EDIT")
        bpy.ops.mesh.select_all(action="SELECT")
        bpy.ops.uv.smart_project(angle_limit=math.radians(60), island_margin=0.01)
        bpy.ops.object.mode_set(mode="OBJECT")
    s.render.bake.use_pass_direct = False
    s.render.bake.use_pass_indirect = False
    s.render.bake.margin = 8
    bpy.ops.object.bake(type="DIFFUSE")
    img.pack()
    return img, tex


def bake_normal_and_color(ob, mat, size=1024):
    """Var olan UV ile renk ve normal (kabartma dahil) fırınlar; malzemeyi glTF uyumlu görüntülere bağlar."""
    _, ctex = bake_basecolor(ob, mat, size, name=f"{ob.name}_renk", unwrap=False)
    nimg = bpy.data.images.new(f"{ob.name}_normal", size, size, float_buffer=False)
    nimg.colorspace_settings.name = "Non-Color"
    ntex = node(mat, "ShaderNodeTexImage", (-300, -700), image=nimg)
    mat.node_tree.nodes.active = ntex
    bpy.ops.object.bake(type="NORMAL", normal_space="TANGENT")
    nimg.pack()
    p = mat.node_tree.nodes["Principled BSDF"]
    nm = node(mat, "ShaderNodeNormalMap", (-100, -700))
    link(mat, ntex.outputs["Color"], nm.inputs["Color"])
    link(mat, nm.outputs["Normal"], p.inputs["Normal"])
    rebind_basecolor(mat, ctex)


def rebind_basecolor(mat, tex):
    """Fırınlanmış görüntüyü Base Color'a bağla (prosedürel ağaç glTF'e çıkmaz)."""
    p = mat.node_tree.nodes["Principled BSDF"]
    link(mat, tex.outputs["Color"], p.inputs["Base Color"])
    # Alt yüzey renk/ağırlık glTF'te yok; asetatın derinliği coat ile korunur.


def export_glb(path, objects):
    bpy.ops.object.select_all(action="DESELECT")
    for o in objects:
        o.select_set(True)
    Path(path).parent.mkdir(parents=True, exist_ok=True)
    bpy.ops.export_scene.gltf(
        filepath=str(path), export_format="GLB", use_selection=True, export_apply=True,
        export_image_format="JPEG", export_jpeg_quality=88, export_materials="EXPORT",
        export_draco_mesh_compression_enable=False, export_yup=True,
    )
    return os.path.getsize(path)
