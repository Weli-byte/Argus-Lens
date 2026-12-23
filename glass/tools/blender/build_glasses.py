"""Argus Glass akıllı gözlük modeli (özgün tasarım; logo ve marka yok).

    blender -b --factory-startup -P glass/tools/blender/build_glasses.py -- --out glass/web/assets/glasses.glb

Eksenler: X genişlik (kullanıcının sağı = -X), Y derinlik (ön yüz -Y'de, kafaya doğru +Y), Z yukarı.
Ekran (dalga kılavuzu) kullanıcının sağ lensinde (-X), kamera sol üst köşede (+X), gizlilik LED'i sağ üstte.
"""
from __future__ import annotations

import math
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import bpy  # noqa: E402
import numpy as np  # noqa: E402

import common as C  # noqa: E402

# Ölçüler (m) — tipik büyük boy akıllı gözlük
LENS = dict(hw=0.0255, hh=0.0205, r_top=0.0065, r_bot=0.0165, taper=0.08)
LENS_CX = 0.0355
FRAME_HALF_DEPTH = 0.0032   # ön-arka kalınlık / 2 (bevel dahil)
BEVEL = 0.0015
WRAP = 1.2                  # y += WRAP * x^2 (yüze doğru kavis)
TEMPLE_LEN = 0.156


def lens_sdf(gx, gy, side):
    return C.sd_round_box(gx, gy, side * LENS_CX, 0.0, **LENS)


def frame_sdf(gx, gy):
    l_in, r_in = lens_sdf(gx, gy, +1), lens_sdf(gx, gy, -1)
    # Üst çerçeve kalın, alt ince; geçiş yumuşak (ani geçiş dış kenarda basamak yapıyordu)
    t = np.clip((gy + 0.008) / 0.016, 0.0, 1.0)
    rim = 0.0041 + 0.0011 * t * t * (3 - 2 * t)
    outer = C.smin(l_in - rim, r_in - rim, 0.004)
    # Kaş hattı uçlara kadar uzanır ve menteşe bloğunu taşır (ayrı kulak parçası yok: basamak oluşmaz)
    brow = C.sd_round_box(gx, gy, 0, 0.0150, 0.0688, 0.0072, 0.0058, 0.0058, taper=0.0)
    bridge = C.sd_round_box(gx, gy, 0, 0.0085, 0.011, 0.0052, 0.0025, 0.0045)
    outer = C.smin(outer, brow, 0.009)
    outer = C.smin(outer, bridge, 0.005)
    return np.maximum(outer, -np.minimum(l_in, r_in))


def wrap_y(x):
    return WRAP * x * x


def front_warp(v):
    v.y += wrap_y(v.x)
    return v


def catmull(ctrl, per_seg):
    """Catmull-Rom eğrisi: kontrol noktaları (y, z, r) arasından yumuşak örnekler."""
    P = np.vstack([ctrl[0], ctrl, ctrl[-1]])
    out = []
    for i in range(1, len(P) - 2):
        p0, p1, p2, p3 = P[i - 1], P[i], P[i + 1], P[i + 2]
        for t in np.linspace(0, 1, per_seg, endpoint=False):
            t2, t3 = t * t, t * t * t
            out.append(0.5 * (2 * p1 + (-p0 + p2) * t + (2 * p0 - 5 * p1 + 4 * p2 - p3) * t2 + (-p0 + 3 * p1 - 3 * p2 + p3) * t3))
    out.append(P[-2])
    return [tuple(x) for x in out]


def plate(name, length, height, thick):
    """Sapın yan yüzüne oturan yuvarlatılmış ince plaka (YZ düzleminde)."""
    xs, ys, gy, gz = C.grid(-length, length, -height, height, 0.0001)
    sd = C.sd_round_box(gy, gz, 0, 0, length / 2, height / 2, height * 0.48, height * 0.48)
    loops = split_loops(C.contours(sd, xs, ys, level=0.0), n_outer=240)[:1]
    ob = C.curve_object(name, loops, thick, 0.0, plane="YZ")
    return ob


def split_loops(loops, n_outer=720, n_hole=420):
    qs = [np.array(l) for l in loops]
    qs.sort(key=lambda q: -abs(C.loop_area(q)))
    out = [C.resample(qs[0].tolist(), n_outer)] + [C.resample(q.tolist(), n_hole) for q in qs[1:]]
    return out


# ------------------------------------------------------------------ malzeme ---

def mat_acetate(variant="kaplumbaga"):
    if variant == "siyah":
        return C.principled("Asetat siyah", **{
            "Base Color": (0.012, 0.012, 0.014, 1), "Roughness": 0.22, "Coat Weight": 1.0,
            "Coat Roughness": 0.035, "Specular IOR Level": 0.5})
    m = C.principled("Asetat kaplumbağa", **{
        "Roughness": 0.24, "Coat Weight": 1.0, "Coat Roughness": 0.04,
        "Subsurface Weight": 0.12, "Subsurface Radius": (0.9, 0.35, 0.12), "Subsurface Scale": 0.002})
    p = m.node_tree.nodes["Principled BSDF"]
    tc = C.node(m, "ShaderNodeTexCoord", (-1200, 0))
    mp = C.node(m, "ShaderNodeMapping", (-1000, 0))
    mp.inputs["Scale"].default_value = (1.0, 1.0, 2.6)  # damarlar yatay uzasın (asetat bloğu kesimi)
    C.link(m, tc.outputs["Object"], mp.inputs["Vector"])
    nz = C.node(m, "ShaderNodeTexNoise", (-800, 100))
    nz.inputs["Scale"].default_value = 95.0
    nz.inputs["Detail"].default_value = 9.0
    nz.inputs["Roughness"].default_value = 0.62
    nz.inputs["Distortion"].default_value = 1.6
    C.link(m, mp.outputs["Vector"], nz.inputs["Vector"])
    vo = C.node(m, "ShaderNodeTexVoronoi", (-800, -200))
    vo.inputs["Scale"].default_value = 160.0
    vo.inputs["Randomness"].default_value = 1.0
    C.link(m, mp.outputs["Vector"], vo.inputs["Vector"])
    mix = C.node(m, "ShaderNodeMix", (-560, 0), data_type="FLOAT")
    mix.inputs["Factor"].default_value = 0.28
    C.link(m, nz.outputs["Fac"], mix.inputs["A"])
    C.link(m, vo.outputs["Distance"], mix.inputs["B"])
    ramp = C.node(m, "ShaderNodeValToRGB", (-350, 0))
    cr = ramp.color_ramp
    cr.interpolation = "B_SPLINE"
    stops = [(0.38, (0.004, 0.0018, 0.0009)), (0.53, (0.030, 0.011, 0.0035)),
             (0.62, (0.17, 0.065, 0.015)), (0.71, (0.42, 0.20, 0.05)), (0.84, (0.62, 0.36, 0.10))]
    cr.elements[0].position, cr.elements[0].color = stops[0][0], (*stops[0][1], 1)
    cr.elements[1].position, cr.elements[1].color = stops[-1][0], (*stops[-1][1], 1)
    for pos, col in stops[1:-1]:
        e = cr.elements.new(pos)
        e.color = (*col, 1)
    C.link(m, mix.outputs["Result"], ramp.inputs["Fac"])
    C.link(m, ramp.outputs["Color"], p.inputs["Base Color"])
    C.link(m, ramp.outputs["Color"], p.inputs["Subsurface Radius"])
    return m


def mat_lens():
    return C.principled("Lens", **{
        "Base Color": (0.86, 0.9, 0.92, 1), "Roughness": 0.015, "Transmission Weight": 1.0, "IOR": 1.55,
        "Thin Film Thickness": 320.0, "Thin Film IOR": 1.38})


def mat_waveguide():
    """Dalga kılavuzu: lensin içinde ince, hafif yanardöner dikdörtgen (dışarıdan zor seçilir)."""
    return C.principled("Dalga kılavuzu", **{
        "Base Color": (0.93, 0.95, 1.0, 1), "Roughness": 0.02, "Transmission Weight": 1.0, "IOR": 1.56,
        "Thin Film Thickness": 260.0, "Thin Film IOR": 1.7})


def mat_metal(dark=False):
    if dark:
        return C.principled("Metal koyu", **{"Base Color": (0.04, 0.04, 0.045, 1), "Metallic": 1.0, "Roughness": 0.32})
    return C.principled("Metal fırçalı", **{
        "Base Color": (0.78, 0.78, 0.8, 1), "Metallic": 1.0, "Roughness": 0.22, "Anisotropic": 0.7})


def mat_cam_glass():
    return C.principled("Kamera camı", **{
        "Base Color": (0.02, 0.02, 0.03, 1), "Roughness": 0.01, "Coat Weight": 1.0, "Coat Roughness": 0.0,
        "Thin Film Thickness": 450.0, "Thin Film IOR": 1.45})


def mat_led():
    return C.principled("Gizlilik LED", **{
        "Base Color": (0.92, 0.92, 0.9, 1), "Roughness": 0.35, "Transmission Weight": 0.6,
        "Emission Color": (1, 1, 1, 1), "Emission Strength": 0.0})


def mat_grille():
    m = C.principled("Hoparlör ızgarası", **{"Base Color": (0.02, 0.02, 0.022, 1), "Roughness": 0.55, "Metallic": 0.6})
    p = m.node_tree.nodes["Principled BSDF"]
    tc = C.node(m, "ShaderNodeTexCoord", (-900, 0))
    vo = C.node(m, "ShaderNodeTexVoronoi", (-700, 0))
    vo.inputs["Scale"].default_value = 2600.0
    vo.inputs["Randomness"].default_value = 0.0
    C.link(m, tc.outputs["Object"], vo.inputs["Vector"])
    ramp = C.node(m, "ShaderNodeValToRGB", (-450, 0))
    ramp.color_ramp.elements[0].position = 0.18
    ramp.color_ramp.elements[0].color = (0.0, 0.0, 0.0, 1)
    ramp.color_ramp.elements[1].position = 0.22
    ramp.color_ramp.elements[1].color = (0.05, 0.05, 0.055, 1)
    C.link(m, vo.outputs["Distance"], ramp.inputs["Fac"])
    C.link(m, ramp.outputs["Color"], p.inputs["Base Color"])
    return m


def mat_touch():
    return C.principled("Dokunmatik yüzey", **{"Base Color": (0.03, 0.03, 0.032, 1), "Roughness": 0.62, "Coat Weight": 0.0})


def mat_gold():
    return C.principled("Şarj teması", **{"Base Color": (1.0, 0.77, 0.34, 1), "Metallic": 1.0, "Roughness": 0.18})


# ------------------------------------------------------------------- yapım ----

def build(variant="kaplumbaga"):
    """Gözlüğü sahneye kurar; {ad: nesne} döner. Tüm parçalar 'Gozluk' boş nesnesine bağlıdır."""
    root = bpy.data.objects.new("Gozluk", None)
    bpy.context.collection.objects.link(root)
    parts = {}
    acetate = mat_acetate(variant)

    # --- Ön çerçeve
    xs, ys, gx, gy = C.grid(-0.082, 0.082, -0.034, 0.034, 0.00025)
    fs = frame_sdf(gx, gy)
    loops = split_loops(C.contours(fs, xs, ys, level=-BEVEL))
    extrude = FRAME_HALF_DEPTH - BEVEL
    frame = C.curve_object("Cerceve", loops, extrude, BEVEL, bevel_res=7, plane="XZ")
    C.warp(frame, front_warp)
    C.smooth(frame)
    C.assign(frame, acetate)
    parts["frame"] = frame

    # --- Lensler (çerçeve oluğuna girer)
    for side, nm in ((+1, "Lens_sol"), (-1, "Lens_sag")):
        ls = lens_sdf(gx, gy, side)
        lp = split_loops(C.contours(ls, xs, ys, level=0.0006), n_outer=360)[:1]
        lens = C.curve_object(nm, lp, 0.0005, 0.0004, bevel_res=4, plane="XZ")
        C.warp(lens, front_warp)
        C.smooth(lens, 60)
        C.assign(lens, mat_lens())
        parts[nm] = lens

    # --- Dalga kılavuzu ekranı (kullanıcının sağ lensi: -X), alt-dış tarafa yakın
    wg_sdf = C.sd_round_box(gx, gy, -LENS_CX - 0.004, -0.003, 0.0075, 0.0075, 0.0012, 0.0012)
    wg_loop = split_loops(C.contours(wg_sdf, xs, ys, level=0.0), n_outer=200)[:1]
    wg = C.curve_object("Dalga_kilavuzu", wg_loop, 0.00008, 0.0, plane="XZ")
    C.warp(wg, lambda v: (setattr(v, "y", v.y + wrap_y(v.x) + 0.0012), v)[1])
    C.assign(wg, mat_waveguide())
    parts["waveguide"] = wg

    # --- Kamera (sol üst köşe, +X) ve LED (sağ üst köşe, -X): çerçevenin en "dolu" noktasına
    def deepest(xmin, xmax, zmin):
        mask = (gx > xmin) & (gx < xmax) & (gy > zmin)
        k = np.argmax(np.where(mask, -fs, -1))
        return float(gx.flat[k]), float(gy.flat[k]), float(-fs.flat[k])
    cx, cz, depth = deepest(0.050, 0.075, 0.004)
    lx, lz, _ = deepest(-0.075, -0.050, 0.004)
    lx = -cx if abs(lx + cx) < 0.004 else lx
    r_cam = min(0.0023, depth * 0.78)
    y_front = wrap_y(cx) - FRAME_HALF_DEPTH
    tilt = (math.radians(90), 0, -math.atan(2 * WRAP * cx))
    bezel = C.cylinder("Kamera_cercevesi", r_cam, 0.0012, (cx, y_front + 0.0003, cz), tilt, bevel=0.00025)
    C.assign(bezel, mat_metal(dark=True))
    glass = C.cylinder("Kamera_cami", r_cam * 0.72, 0.0004, (cx, y_front - 0.00035, cz), tilt, bevel=0.0001)
    C.assign(glass, mat_cam_glass())
    inner = C.cylinder("Kamera_ic", r_cam * 0.38, 0.0003, (cx, y_front - 0.00045, cz), tilt)
    C.assign(inner, C.principled("Kamera merceği", **{
        "Base Color": (0.0, 0.0, 0.0, 1), "Roughness": 0.0, "Thin Film Thickness": 700.0, "Thin Film IOR": 1.6,
        "Coat Weight": 1.0}))
    parts.update(cam_bezel=bezel, cam_glass=glass, cam_inner=inner)
    led = C.cylinder("Gizlilik_LED", 0.0011, 0.0008, (lx, wrap_y(lx) - FRAME_HALF_DEPTH + 0.0002, lz),
                     (math.radians(90), 0, -math.atan(2 * WRAP * lx)), bevel=0.0002)
    C.assign(led, mat_led())
    parts["led"] = led

    # --- Burun pedleri (dökme asetat)
    for s in (+1, -1):
        bpy.ops.mesh.primitive_uv_sphere_add(segments=48, ring_count=24, radius=1,
                                             location=(s * 0.0112, wrap_y(0.0112) + FRAME_HALF_DEPTH + 0.0012, -0.0105))
        pad = bpy.context.active_object
        pad.name = f"Burun_pedi_{'sol' if s > 0 else 'sag'}"
        pad.scale = (0.0016, 0.0032, 0.0062)
        pad.rotation_euler = (math.radians(-12), math.radians(s * 25), 0)
        bpy.ops.object.transform_apply(location=False, rotation=True, scale=True)
        bpy.ops.object.shade_smooth()
        C.assign(pad, acetate)
        parts[pad.name] = pad

    # --- Saplar (yan profil SDF'den), menteşe ve ayrıntılar
    outer_x = max(p[0] for p in loops[0]) + BEVEL
    hinge_x = outer_x - 0.0032
    y_back = wrap_y(hinge_x) + FRAME_HALF_DEPTH
    ys_, zs_, gy2, gz2 = C.grid(-0.012, TEMPLE_LEN + 0.012, -0.045, 0.028, 0.0002)
    # Sap: düzgün merkez eğrisi (Catmull-Rom) boyunca yarıçapı yumuşakça değişen tüp -> yan profil
    ctrl = np.array([(0.0, 0.0140, 0.0058), (0.035, 0.0130, 0.0056), (0.080, 0.0108, 0.0046),
                     (0.118, 0.0080, 0.0034), (0.140, 0.0010, 0.0028), (0.151, -0.0120, 0.0028),
                     (0.157, -0.0250, 0.0031)])
    pts = catmull(ctrl, 30)
    tsdf = None
    for (a, b, ra), (c, d, rb) in zip(pts, pts[1:]):
        seg = C.sd_capsule(gy2, gz2, a, b, c, d, ra, rb)
        tsdf = seg if tsdf is None else np.minimum(tsdf, seg)
    tbevel = 0.0011
    tloops = split_loops(C.contours(tsdf, ys_, zs_, level=-tbevel), n_outer=900)[:1]
    metal = mat_metal()
    for s, nm in ((+1, "Sap_sol"), (-1, "Sap_sag")):
        t = C.curve_object(nm, tloops, 0.0016, tbevel, bevel_res=6, plane="YZ")
        t.location = (s * hinge_x, y_back + 0.0006, 0)
        t.rotation_euler = (0, 0, math.radians(-s * 4.0))  # hafif dışa açılım
        bpy.ops.object.select_all(action="DESELECT")
        t.select_set(True)
        bpy.context.view_layer.objects.active = t
        bpy.ops.object.transform_apply(location=False, rotation=True, scale=False)
        C.smooth(t)
        C.assign(t, acetate)
        parts[nm] = t
        # Menteşe: 3 boğum + pim başı
        for k, dz in enumerate((-0.0032, 0.0, 0.0032)):
            kn = C.cylinder(f"Mentese_{nm}_{k}", 0.00125, 0.0029, (s * (hinge_x - 0.0026), y_back + 0.0004, 0.0140 + dz),
                            verts=32, bevel=0.0002)
            C.assign(kn, metal)
            parts[kn.name] = kn
        # Hoparlör ızgarası (iç yüz, kulak önü): yuvarlatılmış ince plaka
        g = plate(f"Hoparlor_{nm}", 0.016, 0.0024, 0.00012)
        g.rotation_euler = (0, 0, math.radians(-s * 4.0))
        g.location = (s * (hinge_x - 0.0027 - 0.00006) - s * 0.072 * math.sin(math.radians(4.0)), y_back + 0.0006 + 0.072, 0.0072)
        C.assign(g, mat_grille())
        parts[g.name] = g

    # Şarj temasları (sağ sap iç yüzü). Dokunmatik yüzey gerçekte görünmez; modele ayrı parça konmaz.
    for k in range(2):
        yy = 0.020 + k * 0.0026
        pin = C.cylinder(f"Sarj_temasi_{k}", 0.00055, 0.00025,
                         (-(hinge_x - 0.0027 - 0.0001) - yy * math.sin(math.radians(4.0)), y_back + 0.0006 + yy, 0.0090),
                         (0, math.radians(90), 0), verts=24)
        C.assign(pin, mat_gold())
        parts[pin.name] = pin

    for o in parts.values():
        o.parent = root
    parts["root"] = root
    return parts


def main():
    args = C.args_after_dashes()
    out = Path(args[args.index("--out") + 1]) if "--out" in args else C.HERE.parents[1] / "web" / "assets" / "glasses.glb"
    variant = args[args.index("--variant") + 1] if "--variant" in args else "kaplumbaga"
    C.reset()
    parts = build(variant)
    meshes = [o for k, o in parts.items() if k != "root"]
    # glTF: prosedürel desenler (kaplumbağa asetat, ızgara delikleri) nesne başına görüntüye fırınlanır.
    sizes = {"Cerceve": 2048, "Sap_sol": 1024, "Sap_sag": 1024}
    for o in meshes:
        m = o.data.materials[0]
        procedural = any(n.type in ("TEX_NOISE", "TEX_VORONOI") for n in m.node_tree.nodes)
        if not procedural:
            continue
        own = m.copy()
        own.name = f"{m.name} ({o.name})"
        o.data.materials[0] = own
        _, tex = C.bake_basecolor(o, own, sizes.get(o.name, 256 if "Burun" in o.name else 512), name=f"{o.name}_renk")
        C.rebind_basecolor(own, tex)
    size = C.export_glb(out, meshes + [parts["root"]])
    print(f"GLB: {out} {size / 1e6:.2f} MB, {len(meshes)} parça")
    assert size < 8e6, "glasses.glb 8 MB sınırını aştı"
    # Doğrulama: yeniden içe aktar, parça sayısını karşılaştır
    C.reset()
    bpy.ops.import_scene.gltf(filepath=str(out))
    got = [o for o in bpy.data.objects if o.type == "MESH"]
    print(f"Doğrulama: {len(got)} mesh, {len(bpy.data.materials)} malzeme, {len(bpy.data.images)} görüntü")
    assert len(got) == len(meshes), (len(got), len(meshes))


if __name__ == "__main__":
    main()
