# V1: Demo gerçek çekirdeğe bağlı — uygulama planı

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Tek komutla açılan demoda her karar gerçek `glass.core`'dan gelir. Pinch onayı gerçekten bir mail taslağı açar, kamera karesi gerçek Lens'e gider ve kutular gözlüğe döner.

**Architecture:** Masaüstü telefon (`android/desk`, JVM'de gerçek çekirdek) relay'e telefon olarak bağlanır. Yeni bileşenler:
- `--lens` seçeneği: gözlükten gelen `FrameMsg`'yi bellekte Lens'e POST eder.
- `DeskPlatform`: onaylanan eylemi gerçekleştirir; mail için sistemin `mailto:` istemcisini açar.
- `tools/demo_core.py`: relay + desk + tarayıcıyı başlatır, terminal menüsünden sensör, bildirim ve komut gönderir.

`fake_phone.py` demodan çıkar ama eski testler için kalır.

**Tech Stack:** Kotlin/JVM 17 (`java.net.http`), Python 3.14 (pytest, websockets), mevcut relay ve `web/sim3d`.

**Spec:** `glass/docs/SIM2_PLAN.md` §6 V1 + `glass/SPEC.md` (değişmez kurallar).

## Global Constraints

- Yalnızca `glass/` altı değişir.
- Kare ve ses diske yazılmaz. Kare yalnızca bellekte Lens'e gider, günlüğe içerik yazılmaz.
- Sonuçlu eylem yalnızca `ConsentManager` → `Platform.perform` yolundan çalışır.
- Çizim yalnızca `GlassEngine` üzerinden; desk gözlüğe doğrudan mesaj göndermez.
- Görünür metinler Türkçe. Windows'ta `localhost` yerine `127.0.0.1`.
- API anahtarı yazdırılmaz.

## Review Focus

1. **Lens kapalı ya da yavaş:** desk çökmemeli; meşgulken gelen kareler atlanır (tek istek), hata tek satır günlük.
2. **Pinch kart görünmeden ya da 600 ms içinde gelirse:** sayılmamalı (mevcut koruma; e2e testte kart göründükten sonra 700 ms beklenir).
3. **`mailto:` açılamıyorsa** (masaüstü desteği yok, CI): eylem yine denetim kaydına girer, desk "mail istemcisi açılamadı" yazar, çökmez.
4. **Relay'de oda yokken desk bağlanırsa:** gözlük sonradan katıldığında akış başlamalı.
5. **Türkçe karakterler** (stdout UTF-8, `mailto` konu kodlaması).

---

### Task 1: Desk Lens köprüsü (`--lens`)

**Files:**
- Modify: `glass/android/desk/src/main/kotlin/glass/desk/Main.kt`
- Create: `glass/tools/tests/test_demo_core_e2e.py`

**Interfaces:**
- Produces:
  - Desk seçeneği `--lens http://127.0.0.1:8095`.
  - `class LensBridge(url: String, http: java.net.http.HttpClient, onResult: (String?) -> Unit)` ve `fun submit(jpeg: ByteArray): Boolean` (meşgulse false).
  - stdout satırı `{"lens":{"ms":N,"n":K}}`, hata: `{"lens":{"error":"..."}}`.

- [ ] Step 1: E2E testini yaz: `test_kare_lense_gider_kutular_gozluge_doner`.
  - Kurulum: rastgele portta relay (`uvicorn relay:app`), `aiohttp` yerine stdlib `http.server` ile sahte Lens (`/glasses/describe` → `{"objects":[{"name":"vazo","name_en":"vase","box":[0.1,0.1,0.2,0.2],"conf":0.9}],"ms":5}`), `--lens` ile desk, Python gözlük istemcisi.
  - Gözlük `{"type":"frame","jpeg_b64":<1x1 JPEG>,"w":1,"h":1,"ts":1}` gönderir.
  - Beklenen: 10 sn içinde gözlüğe `type=="detect"` gelir, içinde `vazo` var; sahte Lens'e gelen gövde JPEG ile başlar (`\xff\xd8`).
  - Test, desk derlenmemişse (`build/install/desk/bin/desk.bat` yok) `pytest.skip` eder.
- [ ] Step 2: Çalıştır: `py -3.14 -m pytest -q glass/tools/tests/test_demo_core_e2e.py -p no:cacheprovider` → FAIL (detect gelmez).
- [ ] Step 3: Uygula:
  - `LensBridge`: `HttpClient` HTTP/1.1; `Content-Type: image/jpeg`; 6 sn zaman aşımı; meşgul bayrağı.
  - `engine.onFrame = { f -> Base64 çöz; bridge.submit(bytes) }`.
  - Sonuç `loop.submit { engine.onLensResponse(body) }`.
- [ ] Step 4: `cd glass/android && ./gradlew :desk:installDist`, sonra testi çalıştır → PASS.
- [ ] Step 5: Commit `feat(glass): desk --lens ile kare -> Argus Lens -> gözlük`.

### Task 2: `DeskPlatform` + gerçek mail taslağı

**Files:**
- Modify: `glass/android/desk/src/main/kotlin/glass/desk/Main.kt` (Platform yerine `DeskPlatform`)
- Test: `glass/tools/tests/test_demo_core_e2e.py`

**Interfaces:**
- Produces:
  - `class DeskPlatform(openMail: Boolean, emit: (String) -> Unit) : glass.core.Platform`.
  - `perform` → `{"executed":"<kind>","detail":"..."}`.
  - `DraftEmail` için `java.awt.Desktop.mail(URI("mailto:..."))`, yalnızca `openMail && Desktop.isDesktopSupported()`.
  - Desk seçeneği `--mailto on|off` (varsayılan on).
  - `fun mailtoUri(a: Action.DraftEmail): String`: konu ve gövde `URLEncoder` UTF-8, `+` → `%20`.

- [ ] Step 1: Testler:
  - `test_pinch_onayi_mail_taslagi_calistirir`: desk `--mailto off`; stdin `{"consent":"mail"}`; gözlük `consent` alır, `consent_shown` gönderir, 700 ms bekler, `{"type":"input","gesture":"pinch"}` gönderir. Beklenen: desk stdout'ta `"executed":"mail_taslagi"` ve `"audit"` içinde `APPROVED`.
  - `test_cift_pinch_reddeder_eylem_yok`: `double_pinch` → `REJECTED`, `executed` yok.
- [ ] Step 2: Çalıştır → ilk test FAIL (`executed` alanında `detail` yok ya da eski çıktı). Mevcut davranış zaten `executed` yazıyorsa `detail` alanı ile ayırt et.
- [ ] Step 3: `DeskPlatform` + `mailtoUri` uygula. Mail açılamazsa `{"executed":"mail_taslagi","detail":"mail istemcisi açılamadı"}`.
- [ ] Step 4: `installDist` + testler → PASS; ayrıca elle `--mailto on` ile varsayılan mail istemcisinde Türkçe konunun ("Proje planı") doğru göründüğü denenir.
- [ ] Step 5: Commit `feat(glass): desk platformu, pinch onayı gerçek mail taslağı açar`.

### Task 3: Sabit veri temizliği

**Files:**
- Modify: `glass/shared/scenes.json` ("Kettle" → "Su ısıtıcısı"), `glass/shared/labels_tr.json` (`"kettle": "su ısıtıcısı"`), `Main.kt` (`detect` test kancasının etiketi `"vazo"`)
- Test: mevcut `glass/server/tests` + `glass/tools/sim3d_smoke.py` + çekirdek testleri

- [ ] Step 1: `grep -rn "Kettle" glass/shared glass/web glass/tools glass/android/desk` ile yerleri listele.
- [ ] Step 2: Değiştir.
- [ ] Step 3: Çalıştır:
  - `py -3.14 -m pytest -q glass/server/tests --basetemp <tmp>` → hepsi geçer.
  - `cd glass/android && ./core/run_tests.sh` → 162/162.
  - `py -3.14 glass/tools/fake_sensors.py --headless --hizli` → 7/7.
- [ ] Step 4: Commit `fix(glass): örnek sahne ve etiket Türkçe`.

### Task 4: `tools/demo_core.py` (tek komut + terminal menüsü)

**Files:**
- Create: `glass/tools/demo_core.py`, `glass/tools/tests/test_demo_core_menu.py`
- Modify: `glass/README.md` (çalıştırma bölümü), `glass/CLAUDE.md` (komut satırı)

**Interfaces:**
- Produces: `def command_for(key: str, state: dict) -> dict | None`, menü tuşundan desk komutuna saf fonksiyon:
  - `t` → `{"sensors":{"meeting": not state["meeting"]}}`.
  - `1`/`2`/`3`/`4` → hız 0/8/15/45 (3 ve 4 için `inVehicle: true`; 1 ve 2 için `false`).
  - `b` → `{"notify":{"title":"Yeni e-posta","importance":"NORMAL"}}`; `B` → `HIGH` "Toplantı 5 dk sonra"; `k` (kritik) → `CRITICAL` "Acil arama".
  - `m` → `{"consent":"mail"}`.
  - Diğer tuşlar → `None`.
- Produces: `def audit_line_tr(line: str) -> str | None`, desk stdout satırını Türkçe tek satıra çevirir (`audit`, `executed`, `lens`, `state`).
- Çalıştırma:
  - `py -3.14 glass/tools/demo_core.py [--lens http://127.0.0.1:8095] [--no-browser] [--mailto off]`.
  - Relay çalışmıyorsa başlatır, oda kodu üretir, tarayıcıda `http://127.0.0.1:8765/sim3d.html?room=KOD` açar, desk'i başlatır.
  - `--lens` verilmezse Lens'in `/docs` adresine bakar; yanıt veriyorsa kullanır.
  - Çıkışta (q ya da Ctrl+C) başlattığı süreçleri kapatır.

- [ ] Step 1: `test_demo_core_menu.py`:
  - `command_for("t", {"meeting": False}) == {"sensors": {"meeting": True}}`.
  - `command_for("4", ...)["sensors"] == {"speed": 45, "inVehicle": True}`.
  - `command_for("x", ...) is None`.
  - `audit_line_tr('{"executed":"mail_taslagi","detail":"açıldı"}')` içinde "mail_taslagi".
  - `audit_line_tr('{"glasses":{...}}') is None` (gürültü gösterilmez).
- [ ] Step 2: Çalıştır → FAIL (modül yok).
- [ ] Step 3: Uygula. Windows'ta tek tuş okuma: `msvcrt.getwch()`; diğer sistemlerde satır okuma.
- [ ] Step 4: Test → PASS. Elle uçtan uca:
  - Lens + `demo_core.py` başlatılır. Tarayıcıda "Kamerayı paylaş" → kutular.
  - `m` → kart → P → mail istemcisi açılır.
  - `4` → ekran kapanır, `1` → 10 sn sonra açılır.
  - Ekran görüntüleri `glass/docs/img/v1_*.png`.
- [ ] Step 5: Commit `feat(glass): demo_core, tek komutla gerçek çekirdekli demo`.

### Task 5: CI + rapor

**Files:**
- Modify: `.github/workflows/glass.yml` (s3-scenario işi `tools/tests`'i zaten çalıştırıyor; desk `installDist` bu işte var mı kontrol, yoksa e2e testleri skip olur, bu kabul edilir ve raporda yazılır)
- Create: `glass/docs/V1_RAPOR.md` (ne yapıldı, testler, ekran görüntüleri, denenmedi)

- [ ] Step 1: Tüm testler:
  - Çekirdek, relay, sunucu, araçlar (`glass/tools/tests`), duman testi.
  - `fake_sensors --headless`.
- [ ] Step 2: Push, CI izlenir, yeşil olana kadar düzeltilir.
- [ ] Step 3: Commit `docs(glass): V1 raporu`.
