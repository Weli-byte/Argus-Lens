# Argus Glass — Claude Code notları

Şartname: `glass/SPEC.md`. Her sprint istemi "SPEC.md'nin ilgili bölümünü oku" ile başlar. Plan yaz → onay bekle → küçük dilimler → testleri çalıştır, çıktıyı göster, denenmeyenleri "denenmedi" diye yaz.

## Değişmez kurallar

- Mevcut Argus Lens dosyalarına (deponun `glass/` dışı) dokunma; yalnızca `glass/` ve `.github/workflows/glass.yml` eklenir/değişir. İstisna yalnızca sprint isteminde açıkça yazıyorsa (ör. S1: `glasses_api.py` bir satırla bağlanır).
- Karar telefonda (`glass.core`). Gözlük/simülasyon yalnızca çizer, ses çalar, girdi toplar.
- Tüm sayılar `GlassConfig` + `glass/shared/config.json` içinde; ikisi eşit kalmalı (`ConfigFileTest`).
- Çizim mesajları (`DrawMsg`: detect, card, consent) yalnızca `GlassEngine.draw()` üzerinden; L2/L3'te gönderilmez. Simülasyon da L2/L3'te çizmez, `blocked` döner.
- Sonuçlu eylem yalnızca `ConsentManager` üzerinden çalışır; `ActionCard` yalnızca `Action.toCard()` ile doğar.
- Kare/ses diske yazılmaz; API anahtarı (`ApiKey`) günlüğe/ekrana yazılmaz.
- Görünür metinler Türkçe; tıbbi ya da kaza önleme vaadi yok.

## Komutlar

```bash
cd glass/android && ./core/run_tests.sh        # çekirdek (GLASS_CORE_ONLY=1, SDK gerekmez)
cd glass/android && ./gradlew assembleDebug    # SDK: local.properties sdk.dir
cd glass/relay && .venv/Scripts/python -m pytest -q tests
cd glass && ./run_demo.sh                      # relay + simülasyon :8765
py -3.14 glass/tools/demo_core.py               # V1: gerçek çekirdekli demo (relay + sim3d + desk; Lens açıksa kullanır)
python glass/tools/fake_phone.py --room KOD    # sahte telefon (yalnızca eski testler)
py -3.14 -m glass.server.glasses_api           # görü sunucusu :8095 (depo kökünden; torch+CUDA Python 3.14'te)
py -3.14 -m pytest -q glass/server/tests       # görü testleri (GLASS_REAL_MODEL=1 gerçek model)
```

Bu makinede: JDK 21 `C:\Users\weli1\AppData\Local\Programs\Eclipse Adoptium\jdk-21.0.5.11-hotspot` (varsayılan `java` 8, JAVA_HOME ayarla), Android SDK `C:\Users\weli1\Android\Sdk`.

## Yapı

- `android/core/src/main/kotlin/glass/core/`: `Config.kt`, `Protocol.kt` (mesajlar, `Transport`, `FakeTransport`), `Policies.kt` (GlassBox, DrivingPolicy, DrivingLevelTracker, AttentionBudget, CardFormatter), `Features.kt` (Action, ConsentManager, AuditLog, Compensation, LensMemory), `Providers.kt` (ApiKey, ProviderRouter, DemoProvider), `GlassEngine.kt`.
- `android/app/src/main/java/glass/app/`: `MainActivity` (`GlassApp`), `GlassViewModel`, `GlassTheme`, `RelayTransport`.
- `relay/relay.py`: odalar, son durum (driving/compensation/scene) yeniden gönderimi, `peer_left` olayı.
- `web/`: `index.html`, `glass.css`, `glass.js`.
- `server/`: `glasses_api.py` (router + bağımsız uygulama, multipart bellekte ayrıştırılır), `lens_detector.py` (Florence-2 <OD>, güven = etiket × kutu olasılığı). `main.py`'de tek satırla bağlı.
- `android/app`: `CameraCapture` (CameraX, bellek içi), `FrameCodec` (<=720p JPEG, bellekte), `LensClient` (6 sn).
- Windows: `localhost` yerine `127.0.0.1` (IPv6 ~2 sn gecikme).
- S2: `HttpProviders.kt` (Gemini/OpenAI/Claude biçimleri, `HttpPort` ile ağdan bağımsız; anahtar yalnızca başlıkta), `ProviderRouter.askForCard` (3 satır: sığdır → kaydır → bir kez özetlet → kes), `GlassEngine.micAllowed` + rızalı mod (`Action.EnableListening`, pinch ile), `Wer.kt`/`tools/wer.py`. Uygulama: `SecretStore` (Keystore AES-GCM), `OkHttpPort`, `PhoneStt`, `MemoryRecorder` (bellekte WAV), `AiUi.kt`. Sunucu: `server/stt.py` (ffmpeg boru + Whisper), `/glasses/transcribe`.
- Canlı Gemini testi `GEMINI_API_KEY` ortam değişkeniyle çalışır (`GeminiLiveTest`); anahtar asla yazdırılmaz. `gemini-2.0-flash` kapandı; varsayılan `gemini-3.6-flash` + `thinkingLevel: MINIMAL`.
- Kişiselleştirme: `server/memory_store.py` (AES-GCM, anahtar = HKDF(telefon jetonu)), `privacy.py` (KVKK sınıflandırma, [K1] takma ad), `personal.py` (/glasses/ask: kelime düzeltme, 'hatırla', anlam araması, üslup kuralları, hassas -> Ollama yerel, diğerleri -> Gemini model rotasyonu, 429 -> 10 dk atla). Sunucu testleri `--basetemp` ile (Windows temp izni).
- S3: `Sensors.kt` (SensorProvider, SensorFusion), `android/desk` (masaüstü telefon, gerçek çekirdek + relay), `tools/fake_sensors.py --headless`, app `AndroidSensors.kt`, `AuditDb.kt` (Room, KSP 2.2.0-2.0.2).
- S5: `ActionPlanner.kt` (komut -> JSON şema doğrulama), `Features.kt` `ActionExecutor.run` + `Platform` (tek yol; `ConsentOutcome`/`ActionCard` internal), `GlassEngine.handlePlan`; sunucu `/glasses/plan` (bellekten alıcı, hassas -> yerel); app `AndroidPlatform` (ACTION_SENDTO taslak, ACTION_INSERT takvim, notlar); `tools/scenario_c.py --server` (canlı Senaryo C). Desk HTTP istemcisi HTTP/1.1 olmalı (uvicorn h2c 422).
- Sensör bilinmiyorsa L3 kalır (kullanıcı kararı) + bir kez açıklama (`UNKNOWN_SENSORS_*`).
- S7: `Input.kt` (`InputSource`, `FakeInputSource`), `GlassEngine.bindInput`/`consentPending`/`onFrame`; `ConsentManager` ilk `consentPinchGuardMs` (600) içindeki pinch'i yok sayar (testlerde pinch'ten önce saati +600 ms ilerlet). `GlassesRuntime.nav/select` + `Screen.Consent.focus` (gerçek gözlük `Back` göndermiyor; ret = Nav + Select). `FrameMsg` (gözlük -> telefon kamera karesi; relay 256 KB, 2 kare/sn). App: `VolumeKeyInputSource` (ayarda "Ses tuşlarıyla onay"). Ayarlarda gözlük modu radyo düğmesine dokunulmalı (yazı tıklanmaz).
- S7 web: `web/sim3d.html` + `web/sim3d/*.js` (Three.js r188 yerel kopya `web/vendor/three`, importmap), modeller `web/assets/*.glb` (Blender betikleri `tools/blender/`, Blender 5.3: `C:\Program Files\Blender Foundation\Blender 5.3\blender.exe -b --factory-startup -P ...`). Duman testi `py -3.14 -m pytest -q glass/tools/sim3d_smoke.py` (Chromium `--force_high_performance_gpu` ile RTX 4070; yoksa Intel iGPU ~20 fps).
- S8: `PilotMetrics.kt` (anonim özet; `AuditEntry.value` = CONSENT için kart göründü → karar ms), app `PilotExport.kt` (diske yazan TEK dosya; `NoDiskWriteSourceTest` istisnası, içinde görüntü/ses türü yasak), Ayarlar'da sahte bileklik (`DatTransport.mockBand`, MockInputKit). `RadioRow` (satırın tamamı tıklanır; emülatörde kaydırmayı x=1060'tan yap). `tools/calibration.py` (COCO, ~/.cache/glass/coco), `tools/tests` (CI: s3-scenario işi). `fake_sensors --headless` masaüstü telefonu öğlen saat diliminde çalıştırır. Belgeler: PILOT, PILOT_RAPORU, GIZLILIK, BENZERLER, SUNUM, KALIBRASYON, S8_RAPOR. Lens sunucusu Whisper için `GLASS_STT_MODEL=C:/Users/weli1/.cache/glass/whisper-large-v3-turbo` ister.
- V1 (Sim 2): desk `--lens URL` (`LensBridge`, kare bellekte; akış hatası kart değil günlük), `DeskPlatform` (mail = `mailto:` taslak, `--mailto off`), desk oda yoksa gözlüğü bekler. `tools/demo_core.py` + e2e testleri `tools/tests/test_demo_core_e2e.py` (desk derli değilse atlanır). Plan: `docs/SIM2_PLAN.md`, `docs/plans/V1_*.md`.
