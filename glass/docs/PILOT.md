# Pilot planı (S8)

Amaç: Argus Glass'ın anlaşılır olup olmadığını, rahatsız edip etmediğini ve güven verip vermediğini 5–10 kişiyle ölçmek.
Pilot gerçek kişilerle henüz yapılmadı. Yapılan prova ve sonuçları: [`PILOT_RAPORU.md`](PILOT_RAPORU.md).

## 1. Katılımcılar ve kurulum

- 5–10 kişi, 18 yaş üstü. Mümkünse 1–2 kişi gözlük kullanıcısı, 1 kişi görme kısıtlı (telafi modu için).
- Her katılımcı bilgilendirme ve rıza metnini okur (`GIZLILIK.md` 5.4).
- Ortam: masa başı. Gözlük yoksa **3D simülatör** (`web/sim3d.html`, göz görünümü, gerçek web kamerası) + Android
  telefon (Argus Glass uygulaması) + bilgisayarda Argus Lens sunucusu. Gözlük varsa Ray-Ban Display (Meta DAT).
- Bileklik yerine: simülatörde klavye (P = seç, ← → = odak, B = geri) ya da telefonun ses tuşları.
- Oturum başında uygulamada **Günlük → Pilot ölçümleri → "Oturumu başlat"**, sonunda **"Kaydet"**.
  Dosya `Android/data/glass.app/files/pilot/` altına yazılır; yalnızca sayılar içerir.
- Süre: kişi başı ~30 dakika (5 dk tanıtım, 20 dk görevler, 5 dk anket).

## 2. Görev listesi (Senaryo A–G, SPEC §4)

| # | Görev (katılımcıya okunur) | Gözlemci neye bakar | Başarı |
|---|---|---|---|
| A | "Masadaki nesnelere bak; gözlük ne gördüğünü söylüyor mu?" | Kutuların okunması; "Emin değilim" kesikli kutusunun fark edilmesi | Katılımcı en az bir kutuyu doğru okur ve kesikli kutunun anlamını açıklar |
| B | "Toplantıdasın" (Bağlam: toplantı). Gözlemci düşük ve yüksek önemli bildirim yollar | Düşük önemli bildirimde ekranın açılmaması, acilde kısa ses | Katılımcı acil bildirimi fark eder, önemsizden rahatsız olmaz |
| C | "Hocana proje planını gönder" komutu; kartı onayla. Sonra aynısını reddet | Kartın okunması, onay ve ret hareketleri, 20 sn geri sayımın anlaşılması | Onay ve ret ikisi de ilk denemede doğru yapılır, mail kendiliğinden gitmez |
| D | Sürüş (fake_sensors ya da Bağlam: Elle → L3) | Ekranın kapanması, yalnızca kritik sesin gelmesi | Katılımcı neden ekranın kapandığını açıklayabilir |
| E | Telafi: tünel görüş açık. Gözlemci kenarda bir nesne gösterir | Sağ/sol sesin yönünün doğru algılanması | 3 denemenin en az 2'sinde yön doğru söylenir |
| F | "Anahtarımı en son nerede gördüm?" | Cevabın zaman ve "belki" ile anlaşılması | Katılımcı cevabı doğru yorumlar |
| G | Fısıltıyla bir soru sorar; rızalı mod kapalıyken ve açıkken mikrofonun davranışı | 3 satırlık cevabın okunması; rızalı modun pinch ile açılması | Cevap okunur; rızalı mod onaysız açılmaz |

## 3. Ölçümler

Uygulamanın kaydettiği (anonim, `PilotMetrics`):

| Ölçüm | Alan | Hedef |
|---|---|---|
| Ekran açık süresi (toplam ve saatte sn) | `screenOnMs`, `screenOnSecPerHour` | Dikkat bütçesi çalışıyorsa düşük; karşılaştırma için kaydedilir |
| Ekran açılış sayısı | `screenOnCount` | Saatte ≤ 6 (Dikkat Bütçesi kuralı) |
| Lens gecikmesi p50 / p95 | `latency.lens` | p50 ≤ 3 sn (SPEC §9) |
| Soru gecikmesi p50 / p95 | `latency.soru` | Ölçülür, hedef yok |
| Onay karar süresi p50 / p95 (kart göründü → pinch/çift pinch) | `consent.decisionP50Ms/P95Ms` | Kaydedilir; 20 sn sınırına yakınsa kart fazla uzun demektir |
| Onay / ret / süre doldu sayıları | `consent.*` | Süre dolan oranı yüksekse kart anlaşılmıyor demektir |
| Engellenen çizim, ertelenen bildirim | `blocked`, `deferred` | Senaryo B ve D'de > 0 |

Gözlemcinin elle tuttuğu: görev başarısı (evet/hayır/yardımla), hatalı hareket sayısı (yanlış onay ya da ret), not.

## 4. Anket (görevlerden sonra; 1 = hiç katılmıyorum, 5 = tamamen katılıyorum)

**Anlaşılırlık**
1. Gözlükteki kartları kolayca okuyabildim.
2. "Emin değilim" işaretinin ne demek olduğunu anladım.
3. Onay kartında neye onay verdiğimi anladım.
4. Ekranın neden kapandığını (sürüş, toplantı) anladım.

**Rahatsızlık**
5. Gözlük beni gereğinden fazla rahatsız etti. *(ters puanlanır)*
6. Sesli uyarılar fazla ya da yüksekti. *(ters puanlanır)*
7. Ekranda gördüklerim gözümü yordu. *(ters puanlanır)*

**Güven**
8. Gözlüğün benim onayım olmadan bir şey yapmayacağına güveniyorum.
9. Gözlüğün söylediği nesne adlarına güvendim.
10. "Emin değilim" demesi gözlüğe güvenimi artırdı.
11. Görüntülerimin saklanmadığı bilgisi bana yeterince açık anlatıldı.

**Açık uçlu**
12. En çok neyi beğendin?
13. Seni en çok ne rahatsız etti ya da şaşırttı?
14. Gerçek hayatta hangi durumda kullanırdın, hangisinde kullanmazdın?

## 5. Analiz

- Her anket maddesi için ortanca ve dağılım; ters maddeler 6 − puan ile çevrilir.
- Ölçüm dosyaları birleştirilir: kişi başı lens p50'lerin ortancası, toplam onay/ret/süre doldu oranı.
- Başarısız görevler için gözlemci notlarından tema çıkarılır (en fazla 5 tema).
- Rapor: `PILOT_RAPORU.md` içinde "Gerçek pilot" bölümü. Kişi bilgisi yazılmaz (K1…K10).

## 6. Durdurma kuralları

- Katılımcı baş ağrısı, göz yorgunluğu ya da rahatsızlık bildirirse oturum hemen biter.
- Sürüş senaryosu yalnızca simülasyonla (sahte sensör) yapılır, gerçek araçta denenmez.
