# Argus Glass

Meta Ray-Ban Display için telefon merkezli, açık ve denetlenebilir yapay zekâ katmanı. Argus Lens (bu deponun geri kalanı) görü çekirdeğidir. Ayrıntılı şartname: [SPEC.md](SPEC.md).

**Temel ilke:** karar telefonda verilir. Gözlük yalnızca çizer, ses çalar ve girdi (pinch, bileklik) toplar.

Sürüm: **v0.1.0** (S0–S8). Gerçek gözlükte denenmedi (donanım yok); gözlük yerine 2B/3D web simülasyonu ve Meta'nın sahte cihazı (MockDeviceKit) kullanıldı.

```
[Gözlük simülasyonu (2B / 3D web)] <--WebSocket--> [relay] <--WebSocket--> [Telefon: Argus Glass] --HTTP--> [Argus Lens sunucusu]
[Ray-Ban Display ya da sahte cihaz] <------ Meta DAT (Bluetooth) ------>  [Telefon: Argus Glass]
```

## Klasörler

| Klasör | İçerik |
|---|---|
| `android/core` | Saf Kotlin çekirdek (`glass.core`): Glass Box, Sürüş L0–L3, Dikkat Bütçesi, Pinch-to-Consent, Telafi, Lens Belleği, sağlayıcı yönlendirme, protokol. Android'siz, JVM'de test edilir |
| `android/app` | Compose telefon uygulaması (`glass.app`): Kumanda / Ayarlar / Günlük sekmeleri, `RelayTransport` (simülasyon), `DatTransport` (Ray-Ban Display / sahte cihaz), pilot ölçümleri |
| `android/desk` | Masaüstü "telefon": gerçek çekirdek + relay, senaryo betikleri için |
| `relay` | FastAPI WebSocket aktarımı: `/ws?room=KOD&role=phone\|glasses`; gözlük simülasyonunu da `/` adresinden sunar |
| `web` | Gözlük simülasyonu: 2B (`index.html`, 600x600), 3D (`sim3d.html`, Three.js + Blender modelleri), gözlük web uygulaması (`webapp.html`) |
| `shared` | `config.json` (tüm eşikler), `scenes.json` (örnek sahneler), `labels_tr.json` (nesne adları) |
| `server` | Görü `/glasses/describe` (Florence-2), konuşma `/glasses/transcribe` (Whisper), kişisel yardımcı `/glasses/ask`, eylem planı `/glasses/plan`; kare ve ses yalnızca bellekte |
| `tools` | `fake_phone.py`, `fake_sensors.py`, `scenario_c.py`, `photo_to_glasses.py`, `latency_report.py`, `calibration.py`, `wer_eval.py`, `sim3d_smoke.py`, `droid.py`, `blender/` |
| `docs` | Sprint raporları, ölçümler, `PILOT.md`, `PILOT_RAPORU.md`, `GIZLILIK.md`, `BENZERLER.md`, `SUNUM.md`, `KALIBRASYON.md` |

## Çalıştırma

**Argus Lens görü sunucusu (Sprint 1)**: Florence-2, GPU varsa CUDA kullanır.

```bash
# depo kökünden
GLASS_LENS_PORT=8095 py -3.14 -m glass.server.glasses_api     # POST /glasses/describe, GET /glasses/health
py -3.14 glass/tools/photo_to_glasses.py --image foto.jpg --room KOD   # gerçek fotoğrafı simülasyona gönder
py -3.14 glass/tools/latency_report.py --download-coco 30 --relay ws://127.0.0.1:8765   # gecikme raporu
```

**Konuşma tanıma (Sprint 2)**: aynı sunucuda `POST /glasses/transcribe` (Whisper large-v3-turbo, ses yalnızca bellekte). Model yolu `GLASS_STT_MODEL` ile verilebilir.

```bash
powershell -File glass/tools/tts_tr.ps1                                  # 20 cümlelik sentetik Türkçe ses seti
py -3.14 glass/tools/wer_eval.py --server http://127.0.0.1:8095 --label sentetik   # WER (16 kHz ve 8 kHz)
```

**Yapay zekâ (Sprint 2)**: telefonda Ayarlar → Yapay zekâ → Gemini API anahtarı (Android Keystore ile şifreli). Varsayılan model `gemini-3.6-flash`. Anahtar yoksa demo cevabı. Kişiselleştirme fikirleri: `docs/KISISELLESTIRME.md`.

Telefonda Ayarlar → Argus Lens sunucusu: `http://<bilgisayarın IP'si>:8095`. Kumanda → "Fotoğraf çek ve gönder" ya da "Galeriden fotoğraf gönder (test)". Windows'ta araçlarda `localhost` yerine `127.0.0.1` kullanın (IPv6 gecikmesi).

**Kişiselleştirme (S2+)**: aynı sunucuda `/glasses/ask` ve `/glasses/me/*`. Bellek şifreli SQLite'ta tutuluyor (`GLASS_MEMORY_DB`). Hassas sorular yerel modele gidiyor (Ollama `gemma4:e2b`, anlam araması için `embeddinggemma`). Gemini anahtarı sunucuda `GEMINI_API_KEY` ortam değişkeninde. Ayrıntı: `docs/KISISELLESTIRME.md`.

**Sürüş/dikkat senaryosu (S3)**: `cd android && ./gradlew :desk:installDist`, sonra `py -3.14 tools/fake_sensors.py --room KOD` (tarayıcıdaki simülasyonla) ya da `--headless`.

**Gerçek çekirdekli demo (V1, önerilen)**

```bash
py -3.14 -m glass.server.glasses_api      # (isteğe bağlı) Argus Lens: kamera kareleri için
cd glass/android && ./gradlew :desk:installDist && cd ../..
py -3.14 glass/tools/demo_core.py          # relay + 3D simülatör + masaüstü telefon (gerçek glass.core)
```

Tarayıcıda simülatör açılır. "Kamerayı paylaş" ile kareler gerçek Lens'e gider, kutular gözlüğe döner.
Terminal tuşları:
- `m`: mail onay kartı (P = onay; mail istemcinizde taslak açılır, gönderilmez).
- `1`–`4`: hız 0/8/15/45 km/s (sürüş seviyeleri).
- `t`: toplantı.
- `b`/`B`/`k`: bildirim.
- `q`: çıkış.

`--mailto off` mail istemcisini açmaz.

**Gözlük simülasyonu + relay**

```bash
./run_demo.sh                 # http://localhost:8765 adresini tarayıcıda açın
```

Windows'ta (PowerShell):

```powershell
cd glass\relay
py -m venv .venv; .venv\Scripts\pip install -r requirements.txt
.venv\Scripts\python relay.py   # port: GLASS_RELAY_PORT (varsayılan 8765)
```

Simülasyon ekranında bir **oda kodu** görünür. Telefonda Ayarlar → aktarım adresi `ws://<bilgisayarın IP'si>:8765` ve oda kodu → Bağlan. Tarayıcıda **P** = pinch, **D** = çift pinch. Ses için bir kez "Sesi aç" düğmesine basın.

**3D gözlük simülatörü (S7)** — `http://localhost:8765/sim3d.html`

Gerçek gözlük olmadan Ray-Ban Display davranışı: sağ gözde 600x600 tek ekran (20° görüş alanı), bilgisayarın web kamerası gözlük kamerası yerine, Blender'da üretilmiş gerçekçi gözlük ve bileklik modeli (dış görünüm), Neural Band hareketleri klavyede: **P**/sol tık = seç (pinch), **B** = geri (ret), **←/→** = onay kartında Onayla/Reddet odağı, **W** = ekranı aç/kapat, **P basılı + tekerlek** = ses. "Kamerayı paylaş" açılınca kareler (yalnızca bellekte, saniyede 1) telefona, oradan Argus Lens'e gider; kutular gözlük ekranına döner.

Telefonsuz tam demo: `py -3.14 -m glass.server.glasses_api` (Lens) + `./run_demo.sh` + `python tools/fake_phone.py --room KOD --senaryo yok --lens http://127.0.0.1:8095`. Modelleri yeniden üretmek: `tools/blender/KAYNAKLAR.md`. Duman testi: `py -3.14 -m pytest -q tools/sim3d_smoke.py`. Bileklik araştırması: `docs/BILEKLIK_KARAR.md`.

**Pilot ölçümleri (S8)**: telefonda Günlük → Pilot ölçümleri → "Oturumu başlat" … "Kaydet". Dosya `Android/data/glass.app/files/pilot/pilot_*.json`, yalnızca sayılar (ekran süresi, gecikme p50/p95, onay karar süresi). Plan: `docs/PILOT.md`.

**Sahte Ray-Ban Display (S6–S7)**: Ayarlar → Gözlük bağlantısı → "Sahte Ray-Ban Display". Aynı bölümde "Sahte bileklik" düğmeleri (← Onayla, Reddet →, Seç, Geri) Meta DAT giriş yolunu gözlüksüz dener.

**Güven kalibrasyonu**: `py -3.14 glass/tools/calibration.py --n 300` (COCO val2017; sonuç `docs/KALIBRASYON.md`).

**Sahte telefon (Android'siz)**

```bash
cd glass/relay && .venv/bin/pip install -r requirements-dev.txt
.venv/bin/python ../tools/fake_phone.py --room KOD --senaryo hepsi   # A, B, C, D, E
```

**Android**

Android SDK (platform 35) ve JDK 17+ gerekir. `android/local.properties` içine `sdk.dir=...` yazın (git'e girmez).

```bash
cd glass/android
./core/run_tests.sh           # çekirdek testleri (SDK gerekmez)
./gradlew assembleDebug       # APK: app/build/outputs/apk/debug/app-debug.apk
```

**Relay testleri**

```bash
cd glass/relay && .venv/bin/python -m pytest -q tests
```

## Gizlilik

Veri akışı, saklama süreleri ve rıza metni taslakları: [`docs/GIZLILIK.md`](docs/GIZLILIK.md) (hukuki görüş değildir).

### Değişmezler (SPEC 6.11)

Kare ya da ses diske yazılmaz · onaysız sonuçlu eylem yoktur · API anahtarları şifreli saklanır ve günlüğe yazılmaz · telafi ve sürüş özellikleri tıbbi ya da kaza önleme vaadi taşımaz · görünür metinler Türkçedir.
