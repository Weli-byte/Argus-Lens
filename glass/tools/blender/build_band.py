"""Argus Glass bileklik modeli (özgün tasarım): örgü kumaş kayış, sensör modülü, iç yüzde EMG elektrotları, toka.

    blender -b --factory-startup -P glass/tools/blender/build_band.py -- --out glass/web/assets/band.glb

Eksenler: bilek Y ekseni boyunca uzanır; kayış XZ düzleminde elips. Modül üstte (+Z), toka altta (-Z).
"""
from __future__ import annotations

import math
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import bpy  # noqa: E402
import numpy as np  # noqa: E402

import common as C  # noqa: E402

A, B = 0.0315, 0.0255      # bilek kesiti yarı eksenleri (m)
WIDTH = 0.022              # kayış genişliği
THICK = 0.0030             # kayış kalınlığı
N_ELECTRODES = 8


def ellipse(theta, grow=0.0):
    return (A + grow) * np.cos(theta), (B + grow) * np.sin(theta)


def loft_band(n_around=320, n_prof=36):
    """Elips boyunca yuvarlatılmış dikdörtgen kesit; UV: u çevre, v genişlik (örgü deseni için)."""
    prof = []
    hw, ht, r = WIDTH / 2, THICK / 2, THICK * 0.48
    for k in range(n_prof):
        t = 2 * math.pi * k / n_prof
        cx, cy = math.cos(t), math.sin(t)
        # süperelips: kenarları yumuşak dikdörtgen
        px = hw * math.copysign(abs(cx) ** 0.25, cx)
        py = ht * math.copysign(abs(cy) ** 0.25, cy)
        prof.append((px, py))
    verts, faces, uvs = [], [], []
    for i in range(n_around):
        th = 2 * math.pi * i / n_around
        x, z = ellipse(th)
        # dışa normal (elipsin)
        nx, nz = math.cos(th) / A, math.sin(th) / B
        ln = math.hypot(nx, nz)
        nx, nz = nx / ln, nz / ln
        for py_, pt in prof:
            verts.append((x + nx * (pt + ht), py_, z + nz * (pt + ht)))
    for i in range(n_around):
        for k in range(n_prof):
            a = i * n_prof + k
            b = i * n_prof + (k + 1) % n_prof
            c = ((i + 1) % n_around) * n_prof + (k + 1) % n_prof
            d = ((i + 1) % n_around) * n_prof + k
            faces.append((a, b, c, d))
            uvs.append([(i / n_around, k / n_prof), (i / n_around, (k + 1) / n_prof),
                        ((i + 1) / n_around, (k + 1) / n_prof), ((i + 1) / n_around, k / n_prof)])
    me = bpy.data.meshes.new("Kayis")
    me.from_pydata(verts, [], faces)
    uv = me.uv_layers.new(name="UVMap")
    for poly, quad in zip(me.polygons, uvs):
        for li, (u, v) in zip(poly.loop_indices, quad):
            uv.data[li].uv = (u * 6.0, v)  # çevre boyunca 6 tekrar (doku yoğunluğu)
    ob = bpy.data.objects.new("Kayis", me)
    bpy.context.collection.objects.link(ob)
    bpy.ops.object.select_all(action="DESELECT")
    ob.select_set(True)
    bpy.context.view_layer.objects.active = ob
    bpy.ops.object.shade_smooth()
    return ob


def mat_fabric():
    m = C.principled("Örgü kumaş", **{
        "Base Color": (0.030, 0.032, 0.036, 1), "Roughness": 0.85, "Sheen Weight": 0.35, "Sheen Roughness": 0.4,
        "Sheen Tint": (0.6, 0.65, 0.7, 1)})
    p = m.node_tree.nodes["Principled BSDF"]
    uv = C.node(m, "ShaderNodeTexCoord", (-1100, 0))
    w1 = C.node(m, "ShaderNodeTexWave", (-850, 150), wave_type="BANDS", bands_direction="X")
    w1.inputs["Scale"].default_value = 700.0
    w1.inputs["Distortion"].default_value = 1.5
    w1.inputs["Detail"].default_value = 2.0
    w2 = C.node(m, "ShaderNodeTexWave", (-850, -150), wave_type="BANDS", bands_direction="Y")
    w2.inputs["Scale"].default_value = 260.0
    w2.inputs["Distortion"].default_value = 1.0
    for w in (w1, w2):
        C.link(m, uv.outputs["UV"], w.inputs["Vector"])
    mul = C.node(m, "ShaderNodeMath", (-600, 0), operation="MULTIPLY")
    C.link(m, w1.outputs["Fac"], mul.inputs[0])
    C.link(m, w2.outputs["Fac"], mul.inputs[1])
    bump = C.node(m, "ShaderNodeBump", (-350, -200))
    bump.inputs["Strength"].default_value = 0.4
    bump.inputs["Distance"].default_value = 0.0004
    C.link(m, mul.outputs["Value"], bump.inputs["Height"])
    C.link(m, bump.outputs["Normal"], p.inputs["Normal"])
    # iplikler arasında hafif ton farkı
    ramp = C.node(m, "ShaderNodeValToRGB", (-350, 150))
    ramp.color_ramp.elements[0].color = (0.010, 0.011, 0.012, 1)
    ramp.color_ramp.elements[1].color = (0.038, 0.040, 0.045, 1)
    C.link(m, mul.outputs["Value"], ramp.inputs["Fac"])
    C.link(m, ramp.outputs["Color"], p.inputs["Base Color"])
    return m


def build():
    root = bpy.data.objects.new("Bileklik", None)
    bpy.context.collection.objects.link(root)
    parts = {}
    band = loft_band()
    C.assign(band, mat_fabric())
    parts["band"] = band

    # Sensör modülü: üstten bakışta yumuşak dikdörtgen çakıl, bileğe göre kavisli
    xs, ys, gx, gy = C.grid(-0.03, 0.03, -0.025, 0.025, 0.0002)
    sd = C.sd_round_box(gx, gy, 0, 0, 0.0175, 0.0135, 0.0075, 0.0075)
    bev = 0.0022
    loops = C.contours(sd, xs, ys, level=-bev)
    q = [C.resample(max(loops, key=len), 360)]
    pod = C.curve_object("Modul", q, 0.0042 - bev, bev, bevel_res=8, plane=None)
    top = B + THICK + 0.0042

    def bend(v):
        z_band = B * math.sqrt(max(0.0, 1 - (v.x / (A + THICK)) ** 2)) + THICK
        v.z = v.z + z_band + 0.0042 - 0.0006
        return v
    C.warp(pod, bend)
    C.smooth(pod)
    C.assign(pod, C.principled("Yumuşak dokunuşlu plastik", **{
        "Base Color": (0.022, 0.023, 0.026, 1), "Roughness": 0.48, "Coat Weight": 0.35, "Coat Roughness": 0.25}))
    parts["pod"] = pod

    # Modülü çevreleyen ince fırçalı metal halka
    ring_sd = np.maximum(C.sd_round_box(gx, gy, 0, 0, 0.0182, 0.0142, 0.008, 0.008),
                         -C.sd_round_box(gx, gy, 0, 0, 0.0172, 0.0132, 0.0072, 0.0072))
    rl = C.contours(ring_sd, xs, ys, level=0.0)
    rl.sort(key=lambda l: -abs(C.loop_area(np.array(l))))
    ring = C.curve_object("Modul_halkasi", [C.resample(l, 360) for l in rl[:2]], 0.0008, 0.0002, plane=None)
    C.warp(ring, lambda v: (setattr(v, "z", v.z + B * math.sqrt(max(0.0, 1 - (v.x / (A + THICK)) ** 2)) + THICK + 0.0010), v)[1])
    C.smooth(ring)
    C.assign(ring, C.principled("Metal halka", **{"Base Color": (0.72, 0.72, 0.74, 1), "Metallic": 1.0,
                                                   "Roughness": 0.2, "Anisotropic": 0.6}))
    parts["ring"] = ring

    # Durum ışığı (modül üstünde küçük nokta)
    led = C.cylinder("Durum_isigi", 0.0007, 0.0004, (0.011, 0.0, top + 0.0004), verts=24)
    C.assign(led, C.principled("Durum ışığı", **{"Base Color": (0.9, 0.95, 1.0, 1), "Roughness": 0.3,
                                                  "Emission Color": (0.6, 0.85, 1.0, 1), "Emission Strength": 2.0}))
    parts["led"] = led

    # EMG elektrotları: iç yüzde eşit aralıklı paslanmaz çelik yastıklar
    steel = C.principled("Paslanmaz çelik", **{"Base Color": (0.8, 0.8, 0.82, 1), "Metallic": 1.0, "Roughness": 0.16})
    for k in range(N_ELECTRODES):
        th = math.pi / 2 + (k - (N_ELECTRODES - 1) / 2) * (2 * math.pi / (N_ELECTRODES + 2))
        x, z = ellipse(th, grow=-0.0002)
        bpy.ops.mesh.primitive_uv_sphere_add(segments=32, ring_count=16, radius=1, location=(x, 0, z))
        e = bpy.context.active_object
        e.name = f"Elektrot_{k}"
        e.scale = (0.0028, 0.0045, 0.0007)
        e.rotation_euler = (0, math.pi / 2 - th, 0)
        bpy.ops.object.transform_apply(location=False, rotation=True, scale=True)
        bpy.ops.object.shade_smooth()
        C.assign(e, steel)
        parts[e.name] = e

    # Toka (altta): yuvarlatılmış metal çerçeve
    xs2, ys2, gx2, gy2 = C.grid(-0.02, 0.02, -0.02, 0.02, 0.0001)
    buckle = np.maximum(C.sd_round_box(gx2, gy2, 0, 0, 0.0080, 0.0135, 0.0030, 0.0030),
                        -C.sd_round_box(gx2, gy2, 0, 0, 0.0052, 0.0110, 0.0016, 0.0016))
    bl = C.contours(buckle, xs2, ys2, level=-0.0004)
    bl.sort(key=lambda l: -abs(C.loop_area(np.array(l))))
    bk = C.curve_object("Toka", [C.resample(l, 300) for l in bl[:2]], 0.0005, 0.0004, plane=None)
    bk.location = (0, 0, -(B + THICK + 0.0009))
    C.smooth(bk)
    C.assign(bk, steel)
    parts["buckle"] = bk

    for o in parts.values():
        o.parent = root
    parts["root"] = root
    return parts


def main():
    args = C.args_after_dashes()
    out = Path(args[args.index("--out") + 1]) if "--out" in args else C.HERE.parents[1] / "web" / "assets" / "band.glb"
    C.reset()
    parts = build()
    meshes = [o for k, o in parts.items() if k != "root"]
    band = parts["band"]
    m = band.data.materials[0]
    C.bake_normal_and_color(band, m, 1024)
    size = C.export_glb(out, meshes + [parts["root"]])
    print(f"GLB: {out} {size / 1e6:.2f} MB, {len(meshes)} parça")
    assert size < 4e6, "band.glb 4 MB sınırını aştı"
    C.reset()
    bpy.ops.import_scene.gltf(filepath=str(out))
    got = [o for o in bpy.data.objects if o.type == "MESH"]
    print(f"Doğrulama: {len(got)} mesh, {len(bpy.data.materials)} malzeme, {len(bpy.data.images)} görüntü")
    assert len(got) == len(meshes), (len(got), len(meshes))


if __name__ == "__main__":
    main()
