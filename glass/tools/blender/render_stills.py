"""Stüdyo render'ları (Cycles): gözlük ve bileklik, birkaç açı.

    blender -b --factory-startup -P glass/tools/blender/render_stills.py -- --out glass/docs/img [--samples 256] [--quick]
"""
from __future__ import annotations

import math
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import bpy  # noqa: E402
from mathutils import Vector  # noqa: E402

import common as C  # noqa: E402
import build_glasses  # noqa: E402

try:
    import build_band  # noqa: E402
except ImportError:  # bileklik betiği henüz yoksa yalnızca gözlük
    build_band = None


def studio(floor_color=(0.20, 0.20, 0.21)):
    """Kavisli fon (sonsuz stüdyo), yumuşak anahtar ışığı, arka kontur ışığı."""
    bpy.ops.mesh.primitive_plane_add(size=1.6, location=(0, 0.25, -0.0285))
    fl = bpy.context.active_object
    fl.name = "Fon"
    bpy.ops.object.mode_set(mode="EDIT")
    bpy.ops.mesh.subdivide(number_cuts=40)
    bpy.ops.object.mode_set(mode="OBJECT")
    for v in fl.data.vertices:  # arkada yukarı kıvrılan fon
        if v.co.y > 0.15:
            t = v.co.y - 0.15
            v.co.z += t * t * 2.2
    bpy.ops.object.shade_smooth()
    C.assign(fl, C.principled("Fon", **{"Base Color": (*floor_color, 1), "Roughness": 0.55}))

    def area(name, loc, size, energy, color=(1, 1, 1)):
        bpy.ops.object.light_add(type="AREA", location=loc)
        lt = bpy.context.active_object
        lt.name = name
        lt.data.size = size
        lt.data.energy = energy
        lt.data.color = color
        lt.rotation_euler = (Vector((0, 0.03, 0)) - Vector(loc)).to_track_quat("-Z", "Y").to_euler()
        return lt
    area("Anahtar", (-0.35, -0.38, 0.32), 0.45, 7)
    area("Dolgu", (0.45, -0.25, 0.12), 0.6, 1.8, (0.92, 0.95, 1.0))
    area("Kontur", (0.05, 0.45, 0.35), 0.3, 9, (1.0, 0.97, 0.92))


def camera(name, loc, target, lens=85, focus=None, fstop=4.0):
    bpy.ops.object.camera_add(location=loc)
    cam = bpy.context.active_object
    cam.name = name
    cam.data.lens = lens
    cam.rotation_euler = (Vector(target) - Vector(loc)).to_track_quat("-Z", "Y").to_euler()
    cam.data.dof.use_dof = True
    cam.data.dof.focus_distance = (Vector(focus or target) - Vector(loc)).length
    cam.data.dof.aperture_fstop = fstop
    return cam


def render(cam, path):
    s = bpy.context.scene
    s.camera = cam
    s.render.filepath = str(path)
    s.render.image_settings.file_format = "PNG"
    bpy.ops.render.render(write_still=True)
    print("Render:", path)


def main():
    args = C.args_after_dashes()
    out = Path(args[args.index("--out") + 1]) if "--out" in args else C.HERE.parents[1] / "docs" / "img"
    samples = int(args[args.index("--samples") + 1]) if "--samples" in args else 256
    quick = "--quick" in args
    variant = args[args.index("--variant") + 1] if "--variant" in args else "kaplumbaga"
    out = out.resolve()
    out.mkdir(parents=True, exist_ok=True)
    C.reset()
    w, h = (960, 540) if quick else (1920, 1080)
    C.cycles(samples=64 if quick else samples, w=w, h=h)
    C.hdri(strength=0.3)
    studio()
    parts = build_glasses.build(variant)
    root = parts["root"]
    root.location = (0, 0, 0)
    tag = variant
    shots = [
        ("on_34", (-0.30, -0.42, 0.13), (0.0, 0.04, 0.0), parts["cam_bezel"].location),
        ("yan", (-0.50, 0.07, 0.05), (0.0, 0.07, -0.004), None),
        ("ust_on", (0.16, -0.36, 0.26), (0.0, 0.03, 0.0), None),
    ]
    for nm, loc, tgt, focus in shots:
        cam = camera(f"Kamera_{nm}", loc, tgt, focus=focus, fstop=11)
        render(cam, out / f"s7_gozluk_{tag}_{nm}.png")
    if build_band and "--no-band" not in args:
        for o in list(parts.values()):
            o.hide_render = True
        band = build_band.build()
        band["root"].location = (0, 0.03, 0.0)
        band["root"].rotation_euler = (0, 0, math.radians(20))
        cam = camera("Kamera_bileklik", (-0.20, -0.20, 0.16), (0, 0.03, 0.0), fstop=8)
        render(cam, out / "s7_bileklik.png")


if __name__ == "__main__":
    main()
