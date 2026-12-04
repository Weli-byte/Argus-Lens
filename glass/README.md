# Argus Glass

Meta Ray-Ban Display için telefon merkezli, açık ve denetlenebilir yapay zekâ katmanı. Argus Lens (bu deponun geri kalanı) görü çekirdeğidir. Ayrıntılı şartname: [SPEC.md](SPEC.md).

**Temel ilke:** karar telefonda verilir. Gözlük (şimdilik web simülasyonu) yalnızca çizer, ses çalar ve pinch toplar.

```
[Gözlük simülasyonu (web)] <--WebSocket--> [relay] <--WebSocket--> [Telefon: Argus Glass]
```

## Klasörler

| Klasör | İçerik |
|---|---|
| `android/core` | Saf Kotlin çekirdek (`glass.core`): Glass Box, Sürüş L0–L3, Dikkat Bütçesi, Pinch-to-Consent, Telafi, Lens Belleği, sağlayıcı yönlendirme, protokol. Android'siz, JVM'de test edilir |
| `android/app` | Compose telefon uygulaması (`glass.app`): Kumanda / Ayarlar / Günlük sekmeleri, `RelayTransport` |
| `relay` | FastAPI WebSocket aktarımı: `/ws?room=KOD&role=phone\|glasses`; gözlük simülasyonunu da `/` adresinden sunar |
| `web` | Gözlük simülasyonu (600x600, HTML/CSS/JS) |
| `shared` | `config.json` (tüm eşikler), `scenes.json` (örnek sahneler) |
| `tools` | `fake_phone.py`: Android olmadan simülasyonu sürmek için sahte telefon |

## Çalıştırma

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

## Gizlilik değişmezleri (SPEC 6.11)

Kare ya da ses diske yazılmaz · onaysız sonuçlu eylem yoktur · API anahtarları şifreli saklanır ve günlüğe yazılmaz · telafi ve sürüş özellikleri tıbbi ya da kaza önleme vaadi taşımaz · görünür metinler Türkçedir.
