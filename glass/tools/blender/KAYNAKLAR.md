# Blender varlıkları — kaynaklar ve lisanslar

- Modeller (`build_glasses.py`, `build_band.py`) bu depoda sıfırdan, prosedürel olarak üretilir. Özgün tasarım; Ray-Ban / Meta logosu, adı ya da kasa kopyası yoktur.
- Stüdyo ışığı: Poly Haven `studio_small_09` HDRI (CC0, https://polyhaven.com/a/studio_small_09). Betik çalışınca `hdri/` altına indirilir, depoya girmez.
- Araç: Blender 5.3.1 (GPL). Üretilen `.glb` ve `.png` dosyaları bizim çıktımızdır.

Yeniden üretmek (depo kökünden, `glass/` içinde):

```bash
blender -b --factory-startup -P tools/blender/build_glasses.py -- --out web/assets/glasses.glb
blender -b --factory-startup -P tools/blender/build_band.py -- --out web/assets/band.glb
blender -b --factory-startup -P tools/blender/render_stills.py -- --out docs/img            # kaplumbağa + bileklik
blender -b --factory-startup -P tools/blender/render_stills.py -- --out docs/img --variant siyah --no-band
```
