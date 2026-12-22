# Sprint 7: Bileklik girişi + gerçekçi 3D web gözlük simülatörü — Uygulama Planı

> **Ajanlar için:** Görev görev uygula (superpowers:executing-plans ya da subagent-driven-development). Adımlar `- [ ]` ile izlenir.

**Amaç:** Gerçek gözlük alınamadığı için Ray-Ban Display'in davranışını (tek göz 600x600 ekran, kamera, ses, bileklik hareketleri) tarayıcıda birebir kurallarla taklit eden, Blender'da üretilmiş gerçekçi modelli bir simülatör ve SPEC 6.10 / Sprint 7'nin bileklik girişini (InputSource + 600 ms kazara pinch koruması) yapmak.

**Mimari:** Karar telefonda kalır (SPEC 5). Simülatör yalnızca çizer, ses çalar, girdi ve kamera karesi toplar; aynı aktarım sunucusu (relay) ve aynı protokolle bağlanır, böylece gerçek gözlük gelince yalnızca Transport değişir. 3D sahne Three.js ile çizilir; gözlük ve bileklik modelleri Blender'da Python betiğiyle (tekrar üretilebilir) yapılıp `.glb` olarak dışa aktarılır. Ekranın kendisi mevcut `glass.js` DOM'udur; 3D görünümde CSS3DRenderer ile sağ lensin üstüne yerleştirilir (HUD tek yerde çizilir).

**Teknolojiler:** Kotlin çekirdek (mevcut), FastAPI relay (mevcut), Three.js (yerel kopya, `web/vendor/three/`), Blender 4.x + Cycles (bpy betikleri), Poly Haven CC0 HDRI.

**Spec:** `glass/SPEC.md` §5, §6.4, §6.10, §6.11, §6.12, Sprint 7. Kapsam genişletmesi kullanıcı onayı: 2026-12-23 ("S7 = bileklik + 3D web simülatörü, model asla basit olmasın, görseller çok gerçekçi").

## Genel kısıtlar

- Depo kuralı: her şey `glass/` altında; mevcut Argus Lens dosyalarına dokunulmaz. Dal: `glass-baslangic`.
- Kare ya da ses diske yazılmaz, günlüğe yazılmaz (6.11-1/2). Webcam kareleri yalnızca bellekte.
- Onaysız sonuçlu eylem yok (6.11-3). Görünür tüm metinler Türkçe (6.11-6).
- Ekran: 600x600, kartta ≤3 satır, satır ≤~28 karakter, bilgi kartı 4 sn, ≤5 kutu, yanıp sönme yok, kontrast ≥7:1 (6.12).
- Onay kartı ilk **600 ms** içinde gelen `pinch`'i yok sayar (Sprint 7-3). Onay süresi 20 sn (mevcut `consentTimeoutS`).
- Model özgün tasarım: Ray-Ban/Meta logosu, adı ya da birebir kasa kopyası yok; "benzer akıllı gözlük" sınıfı.
- Üçüncü taraf varlıklar yalnızca serbest lisanslı (Three.js MIT, Poly Haven CC0); lisans `web/vendor/three/LICENSE` ve `tools/blender/KAYNAKLAR.md`'de.
- Hedef: RTX 4070'te 1080p ≥30 fps; `glasses.glb` ≤8 MB, `band.glb` ≤4 MB.

## İnceleme odağı (testle bağlanır)

1. Kamera izni reddedilir / kamera yok → simülatör çökmez, 3D oda arka planına geçer, Türkçe bilgi gösterir (Görev 5 testi).
2. WebGL yok → `index.html` (2D simülasyon) bağlantısı gösterilir (Görev 5 testi).
3. `P` tuşu basılı tutulunca (tuş tekrarı) birden çok pinch gitmez; yalnızca ilk basış sayılır (Görev 5 testi).
4. Sekme arka plana geçince kare gönderimi durur; geri gelince devam eder (Görev 5 testi).
5. Aşırı büyük ya da çok sık kare relay'de düşürülür, içeriği günlüğe yazılmaz (Görev 3 testi).

## Dosya yapısı

| Dosya | Sorumluluk |
|---|---|
| `docs/BILEKLIK_KARAR.md` | Adım 0 araştırma tablosu + taklit edilecek gerçek özellik listesi |
| `android/core/.../Input.kt` (yeni) | `InputSource` arayüzü, `FakeInputSource` |
| `android/core/.../Features.kt` | `ConsentManager` 600 ms koruması |
| `android/core/.../Config.kt` | `consentPinchGuardMs = 600` |
| `android/core/.../Protocol.kt` | `frame` mesajı (gözlük → telefon) |
| `android/core/src/test/.../Sprint7Test.kt` (yeni) | çekirdek testleri |
| `android/app/.../VolumeKeyInputSource.kt` (yeni) | kapalı bileklik alternatifi: ses tuşları |
| `relay/relay.py`, `relay/tests/test_relay.py` | `frame` iletimi, boyut/sıklık sınırı |
| `tools/fake_phone.py` | `--lens` ile kareyi Lens sunucusuna gönderip `detect` döndürme (telefonsuz tam demo) |
| `tools/blender/build_glasses.py`, `build_band.py`, `render_stills.py`, `common.py` | prosedürel model, malzeme, bake, glb dışa aktarma, Cycles render |
| `web/assets/glasses.glb`, `web/assets/band.glb` | üretilen modeller |
| `web/sim3d.html`, `web/sim3d/{scene,eyeview,band,frames}.js`, `web/sim3d.css` | 3D simülatör |
| `web/glass.js` | küçük değişiklik: eksik öğelere tolerans, `window.glassSim` dışa açma |
| `tools/sim3d_smoke.py` | Playwright ile otomatik duman testi |
| `docs/S7_RAPOR.md` | sprint raporu |

---

### Görev 0: Bileklik araştırması ve karar belgesi (KOD YOK, onay bekler)

**Dosyalar:** Oluştur `docs/BILEKLIK_KARAR.md`

- [ ] Resmî kaynaklardan (Meta Wearables Developer Center, DAT dokümanları/GitHub, Meta duyuruları): Meta Neural Band ve diğer bileklikler (ör. Mudra, Wear OS saat hareketleri) üçüncü taraf uygulamaya "açık / kısmen / kapalı" tablosu; her satırda kaynak bağlantısı.
- [ ] Aynı belgede "simülatörde taklit edilecek gerçek özellikler" listesi, her biri kaynaklı: ekran (çözünürlük, göz, görüş alanı), kamera, mikrofon, hoparlör, Neural Band hareketleri (seç, geri, kaydırma, uyandırma vb.). Kaynakla doğrulanamayan özellik "doğrulanmadı" diye işaretlenir ve simülatöre varsayılan olarak girmez.
- [ ] Karar: açıksa → bileklik `InputSource`; kapalı/kısmense → ses tuşu + ekran düğmesi alternatifi (Görev 2). **Kullanıcı onayı bekle.**

### Görev 1: Çekirdek — InputSource ve 600 ms kazara pinch koruması

**Dosyalar:** Oluştur `android/core/src/main/kotlin/glass/core/Input.kt`; Değiştir `Features.kt:137-190`, `Config.kt`; Test `android/core/src/test/kotlin/glass/core/Sprint7Test.kt`

**Arayüzler:**
- Üretir: `interface InputSource { fun start(onGesture: (Gesture) -> Unit); fun stop() }`
- Üretir: `class FakeInputSource : InputSource { fun emit(g: Gesture) }` (başlatılmamışsa `emit` hiçbir şey yapmaz)
- Üretir: `GlassConfig.consentPinchGuardMs: Long = 600` — aynı değer `glass/shared/config.json`'a da eklenir (`ConfigFileTest` eşitliği denetler).
- `ConsentManager.Pending`'e `shownAtMs: Long` eklenir (request anındaki `nowMs`).

- [ ] **Adım 1: Başarısız testleri yaz** (`Sprint7Test`):
  - `pinch_599ms_yok_sayilir_600ms_onaylar`: request t=0; `onInput(PINCH, 599)` → `null` ve kart hâlâ bekliyor; `onInput(PINCH, 600)` → `APPROVED`.
  - `cift_pinch_korumasiz_reddeder`: request t=0; `onInput(DOUBLE_PINCH, 100)` → `REJECTED`, how=`DOUBLE_PINCH`.
  - `koruma_suresinde_zaman_asimi_bozulmaz`: request t=0; yalnızca t=300 pinch; `tick(20_000)` → `TIMEOUT`.
  - `fake_kaynak_onay_ret`: `FakeInputSource` → engine'e bağlanır; t=700 `emit(PINCH)` onaylar; ikinci istekte `emit(DOUBLE_PINCH)` reddeder; `stop()` sonrası `emit` etkisiz.
  - `ozellik_1000_rastgele`: sabit tohumla 1000 rastgele girdi dizisi; hiçbir dizide 600 ms'den önce gelen tek pinch `APPROVED` üretmez; her kart tam bir AuditEntry ile kapanır.
- [ ] **Adım 2:** Çalıştır `./gradlew :core:test --tests "glass.core.Sprint7Test"` → derleme hatası/FAIL beklenir.
- [ ] **Adım 3:** Uygula. Koruma yalnızca `PINCH` için; yok sayılan pinch için AuditEntry yazılmaz (kart kapanmadı).
- [ ] **Adım 4:** Çalıştır `./gradlew :core:test` → tüm çekirdek testler (135 + yeni) PASS.
- [ ] **Adım 5:** Commit `feat(glass): S7 InputSource ve 600 ms kazara pinch koruması`

### Görev 2: Telefon tarafı alternatif girdi (Görev 0 kararına göre)

**Dosyalar:** Oluştur `android/app/src/main/java/glass/app/VolumeKeyInputSource.kt`; Değiştir `GlassViewModel.kt` (InputSource'u engine'e bağlama), `MainActivity` tuş olayları.

**Arayüzler:** Tüketir `InputSource`. Eşleme: ses açma = `PINCH`, ses kısma = `DOUBLE_PINCH`, yalnızca onay kartı açıkken yakalanır (değilse sistem sesi normal çalışır). Ayarlarda "Ses tuşlarıyla onay" anahtarı, varsayılan kapalı.

- [ ] Emülatörde `glass/tools/droid.py` ile `KEYCODE_VOLUME_UP` gönder → onay kartı `APPROVED`; `KEYCODE_VOLUME_DOWN` → `REJECTED`. Kart yokken ses değişir (kanıt: logcat + ekran görüntüsü).
- [ ] `./gradlew assembleDebug` OK.
- [ ] Commit `feat(glass): S7 ses tuşu girdi kaynağı`

### Görev 3: Kamera karesi gözlükten telefona (gerçek DAT akışının taklidi)

**Dosyalar:** Değiştir `relay/relay.py`, `relay/tests/test_relay.py`, `tools/fake_phone.py`, `android/core/.../Protocol.kt`; Test `Sprint7Test.kt`

**Arayüzler:**
- Mesaj (gözlük → telefon): `{"type":"frame","jpeg_b64":str,"w":int,"h":int,"ts":int}`.
- Relay sınırları: kare ≤ 256 KB (base64 dahil), oda başına ≤ 2 kare/sn; aşanlar düşürülür, sayaç artar, içerik günlüğe yazılmaz.
- `fake_phone.py --lens http://127.0.0.1:8095`: kareyi `/glasses/describe`'a gönderir, dönen sonucu mevcut `detect` mesajı olarak gözlüğe yollar.

- [ ] Relay testleri: `test_frame_telefona_iletilir`, `test_buyuk_frame_dusurulur`, `test_hizli_frame_dusurulur`, `test_frame_diske_ve_gunluge_yazilmaz` (geçici dizin dosya sayısı değişmez; caplog'da `jpeg_b64` içeriği yok).
- [ ] Çekirdek: `frame_mesaji_cozulur` (Protocol ayrıştırır; engine yok sayar, hata vermez).
- [ ] Çalıştır `relay/.venv/Scripts/python -m pytest relay/tests -q` ve `./gradlew :core:test` → PASS.
- [ ] Android uygulamasında RelayTransport'tan gelen `frame` → CameraX ile aynı Lens istemcisine bağlama (emülatörde fake kare ile denenir; gerçek telefonda denenmezse rapora "denenmedi").
- [ ] Commit `feat(glass): S7 gözlük kamerası karesi relay üzerinden telefona`

### Görev 4: Blender ile gerçekçi gözlük ve bileklik modeli

**Dosyalar:** Oluştur `tools/blender/{common,build_glasses,build_band,render_stills}.py`, `tools/blender/KAYNAKLAR.md`; Üret `web/assets/glasses.glb`, `web/assets/band.glb`, `docs/img/s7_gozluk_*.png`. `.gitignore`: `tools/blender/hdri/`, `tools/blender/cache/`.

**Çalıştırma:** `blender -b -P tools/blender/build_glasses.py -- --out web/assets/glasses.glb` (aynısı band için). Betikler idempotent: boş sahneden başlar, aynı girdiyle aynı çıktı.

**Model gereksinimleri (basit şekil YOK):**
- Gözlük: kalın asetat ön çerçeve (eğri profil + solidify + bevel + subdivision, yumuşak kenarlar), burun pedleri, metal menteşeler (pim ve vida detayı), saplarda hoparlör ızgarası, sağ sapta dokunmatik yüzey dokusu, ön sol köşede kamera modülü (cam, iç halka, lens yansıması), sağda gizlilik LED'i, sağ lensin içinde dalga kılavuzu (waveguide) ekran bölgesi, şarj temas noktaları, ince yazılar yok/logo yok.
- Malzemeler (Principled BSDF): asetat (clearcoat, hafif alt yüzey saçılması, prosedürel kaplumbağa kabuğu ve düz siyah iki renk seçeneği), lens (transmission + renk tonu + ince film yansıması), metal (anisotropik fırçalanmış), kamera camı.
- glTF için prosedürel dokular 2K görüntüye bake edilir (baseColor, roughness, normal); `KHR_materials_transmission`, `KHR_materials_clearcoat` korunur.
- Bileklik: elastomer/kumaş kayış (dokulu normal haritası), sensör modülü, toka.
- Render: Cycles, CC0 HDRI stüdyo ışığı, alan derinliği; 3 açı 1920x1080 (`render_stills.py`).

- [ ] Betikler headless çalışır, çıkış kodu 0; `.glb` boyutları sınır içinde (konsola yazdırılır).
- [ ] Doğrulama: Blender'da `.glb` yeniden içe aktarılır, mesh/malzeme sayısı ve doku sayısı beklenenle eşleşir (betik sonunda assert).
- [ ] Görsel kontrol: 3 render kullanıcıya gösterilir; **kullanıcı görünümü onaylamadan Görev 5'in dış görünüm kısmı bitmiş sayılmaz.** Geri bildirime göre yineleme.
- [ ] Commit `feat(glass): S7 Blender gözlük ve bileklik modelleri`

### Görev 5: Three.js 3D simülatör (göz görünümü + dış görünüm + bileklik)

**Dosyalar:** Oluştur `web/sim3d.html`, `web/sim3d.css`, `web/sim3d/scene.js`, `web/sim3d/eyeview.js`, `web/sim3d/band.js`, `web/sim3d/frames.js`, `web/vendor/three/` (sabit sürüm, MIT lisans dosyasıyla), `tools/sim3d_smoke.py`; Değiştir `web/glass.js` (yalnızca: eksik öğe kontrolü, `window.glassSim = { input, send, state }`).

**Arayüzler:**
- `scene.js`: `createScene(container: HTMLElement) -> { setView("goz"|"dis"), displayAnchor: CSS3DObject, dispose() }`. ACES ton eşleme, sRGB, PMREM ile HDRI ortamı, yumuşak gölge, `glasses.glb` + `band.glb` yükleme, dış görünümde OrbitControls.
- `eyeview.js`: `startEyeView(video: HTMLVideoElement) -> Promise<"kamera"|"oda">`. Webcam tam ekran arka plan; izin yok/kamera yok → HDRI 3D oda + "Kamera izni yok, 3D oda gösteriliyor" bilgisi. Ekran sağ gözde, yarı saydam, hafif ışıma; sol göz boş (tek göz). Ekran boyutu Görev 0'daki görüş alanı değerinden hesaplanır.
- `band.js`: `bindBand(input: (g: "pinch"|"double_pinch") -> void)`. Klavye: `P`/sol tık = pinch, `D` = çift pinch, `W` = ekranı uyandır/kapat (yalnız yerel), oklar = kaydırma (yalnız yerel, Görev 0'da doğrulanırsa). `e.repeat` olan tuş olayları yok sayılır. Her harekette bileklik modelinde kısa animasyon (yanıp sönme değil).
- `frames.js`: `startFrames(video, send, {fps: 1, maxBytes: 256*1024}) -> stop()`. Kanvasa çiz → JPEG (kalite 0.7, en fazla 640 px genişlik) → `send({type:"frame",...})`. Varsayılan KAPALI, "Kamerayı paylaş" düğmesiyle açılır; `document.hidden` iken durur. Hiçbir kare saklanmaz.
- HUD: mevcut `#display` DOM'u; göz görünümünde CSS katmanı, dış görünümde `displayAnchor` ile sağ lensin üstünde.

- [ ] `tools/sim3d_smoke.py` (Playwright, Chromium, sahte kamera bayrakları `--use-fake-device-for-media-stream`): relay'i başlat → `sim3d.html` aç → `fake_phone.py` bağla →
  - `test_kart_3_satir_28_karakter` ve `test_en_fazla_5_kutu` (mevcut kuralların 3D sayfada da geçtiği),
  - `test_pinch_onay_kartini_kapatir` (t>600 ms), `test_tus_tekrari_tek_pinch` (keydown repeat → relay'e tek `input`),
  - `test_kamera_izni_yok_oda_moduna_gecer` (izin reddiyle aç),
  - `test_webgl_yok_2d_baglanti` (`--disable-webgl`),
  - `test_sekme_gizliyken_kare_gitmez`,
  - `test_fps_30_uzeri` (5 sn ortalama, `requestAnimationFrame` sayacı; GPU'lu makinede),
  - ekran görüntüleri `docs/img/s7_sim_goz.png`, `s7_sim_dis.png`.
- [ ] Çalıştır `relay/.venv/Scripts/python tools/sim3d_smoke.py` → tümü PASS.
- [ ] Görsel kontrol: iki görünümün ekran görüntüsü kullanıcıya gösterilir.
- [ ] Commit `feat(glass): S7 gerçekçi 3D web gözlük simülatörü`

### Görev 6: Uçtan uca demo, belgeler, CI, rapor

**Dosyalar:** Değiştir `run_demo.sh`, `README.md`, `CLAUDE.md`, CI iş akışı (`Sprint7Test` + yeni relay testleri; smoke testi CI'da GPU olmadığından yalnızca WebGL-yok ve kural testleriyle); Oluştur `docs/S7_RAPOR.md`.

- [ ] Telefonsuz tam demo: relay + Lens sunucusu + `fake_phone.py --lens` + `sim3d.html`: webcam'deki nesne 3D gözlük ekranında kutuyla görünür; ajan eylemi onay kartı pinch ile onaylanır. Ekran görüntüsü rapora.
- [ ] Gerçek telefonla demo (Redmi 12 / emülatör `argus35`): telefon uygulaması simülatöre bağlanır, onay ses tuşuyla verilir.
- [ ] Push → CI tüm işler yeşil (run numarası rapora).
- [ ] `S7_RAPOR.md`: kısa Türkçe rapor (kabul ölçütleri, yapılanlar, kararlar, "denenmedi").

## Kabul ölçütleri

1. Onay kartı seçilen girdiyle (simülatör bilekliği ve/veya ses tuşu) onaylanır/reddedilir; 600 ms koruması testli.
2. `BILEKLIK_KARAR.md` kaynaklı.
3. 3D simülatör: göz görünümü (webcam + tek göz 600x600 ekran) ve dış görünüm (Blender modeli, ekran lens üstünde) çalışır; 6.12 kuralları 3D sayfada da testli.
4. Model render'ları kullanıcı tarafından "gerçekçi" diye onaylandı.
5. Kare diske/günlüğe yazılmıyor (relay testi), CI yeşil.

## Bilinen riskler

- Görev 0 sonucu Neural Band'in kapalı çıkması muhtemel; bu durumda simülatör bilekliği yine gerçek hareket setini taklit eder, telefon tarafında ses tuşu kullanılır.
- Gerçekçilik için en uzun iş Görev 4; birkaç görsel yineleme beklenir.
- Gerçek görüş alanı/parlaklık değerleri kaynakla doğrulanamazsa varsayılan değer kullanılır ve raporda belirtilir.
