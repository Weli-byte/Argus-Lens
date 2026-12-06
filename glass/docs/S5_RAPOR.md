# Sprint 5: Ajan eylemleri (mail taslağı, takvim, not)

## Akış
Komut ("Hocaya planı gönder") → plan (yapay zekâ JSON üretir, telefonda `ActionPlanner.parse` doğrular) → gözlükte onay kartı (20 sn) → pinch / çift pinch / süre bitimi / bağlantı kopması → `AuditEntry` → yalnızca onaylıysa `ActionExecutor.run` → `Platform` (Android Intent).

- **Tek çalıştırma yolu:** `ActionExecutor.run(action, consent)`. Onay sonucu (`ConsentOutcome`) dışarıdan oluşturulamaz (internal constructor). Aynı onay ikinci kez kullanılamaz ve başka bir eylem için geçmez.
- **Kart-eylem eşitliği:** kart yalnızca `Action.toCard()` ile üretilir (`ActionCard` internal constructor). Android Intent dosya ekleyemediği için ek varsa kartta "(elle ekle)" yazar; kart, eylemin yapacağını birebir söyler.
- **Eksik alan:** e-posta adresi geçersizse ya da tarih belirsizse eylem kurulmaz, kısa soru sorulur. Şemaya uymayan cevap reddedilir.
- **Kişisel bellek:** sunucudaki `/glasses/plan`, alıcının e-postasını bellekten bulur. E-posta hassas bilgi sayıldığı için bu plan yalnızca yerel modelle yapılır, Gemini'ye gitmez.
- **Android:** mail için `ACTION_SENDTO` ile e-posta uygulamasının taslak penceresi açılır, gönderilmez. Takvim için `ACTION_INSERT` ile ekleme ekranı açılır, davet gönderilmez. Not, uygulamanın "Notlarım" listesine eklenir.
- **Sürüş L2/L3:** kart çıkmaz, eylem otomatik reddedilir, telefona "Sürüş nedeniyle ertelendi" bildirimi gelir.

## Testler
- Özellik testi: 1000 rastgele olay dizisi (plan, pinch, çift pinch, süre, bağlantı kopması, sürüş). Onaysız dış etki her denemede sıfır; her onay en fazla bir etki.
- Ayrıca: aynı id iki kez çalışmıyor, kart ile eylem alanları eşit (200 rastgele eylem), şema/eksik alan/desteklenmeyen eylem, sunucuda gizlilik yönlendirmesi.

## Senaryo C, canlı (`tools/scenario_c.py --server`, gerçek çekirdek + gerçek modeller)
| Durum | Sonuç |
|---|---|
| "Hocaya proje planını gönder, ek olarak plan.pdf" + pinch | Kart: Kime: ayse.yilmaz@uni.edu / Konu / Ek: plan.pdf (elle ekle) → APPROVED → 1 eylem |
| aynısı + çift pinch | REJECTED → eylem yok |
| aynısı + hiçbir şey (20 sn) | TIMEOUT → eylem yok |
| "Yarın saat 15'te kütüphanede çalışma ekle" + pinch | Takvim kartı 07.12 15:00 – 16:00 → 1 eylem |
| "Süt almayı not al" + pinch | Not kartı → 1 eylem |
| "Anneme mesaj at" | Mesaj gönderme yok; model e-posta adresini sordu → kart yok, eylem yok |

Bulunan hata: masaüstü telefonun Java HTTP istemcisi düz HTTP'de HTTP/2'ye yükseltme başlığı gönderiyordu, uvicorn da isteği boş okuyordu (422). İstemci HTTP/1.1'e sabitlendi. Android'deki OkHttp bu davranışı göstermiyor.

## Ek: sensör izni kararı (kullanıcı, 7 Aralık 2026)
Hareket bilgisi yoksa gözlük ekranı kapalı kalır (güvenli taraf). Kullanıcıya bir kez açıklama yapılır: telefonda bildirim ("Sensör izinlerini verin ya da Elle moda geçin") ve gözlükte kısa ses. Testli.

## Denenmedi
Telefonda gerçek e-posta ve takvim uygulamalarının açılması, "Notlarım" ekranı (telefon yok).
