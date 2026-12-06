# Sprint 3: Dikkat Bütçesi ve Sürüş politikası sensörlerle

## Sensörler (telefon, yalnızca ön planda ve izinle)

| Kaynak | Ne sağlar | Değer yoksa |
|---|---|---|
| FusedLocation hızı | km/s (15 sn'den eski ölçüm geçersiz) | null |
| Activity Recognition IN_VEHICLE giriş/çıkış | araçta mı | null |
| Bluetooth araç kiti (HEADSET/A2DP, sınıf CAR_AUDIO/HANDSFREE) | araçta mı | null |
| Takvim "şu an meşgul etkinlik var mı" (yalnızca kimlik sütunu okunur) | toplantıda mı | null |

Birleştirme (`SensorFusion`, çekirdek, testli):
- Elle ayar her şeyden önce gelir.
- Herhangi bir sinyal "araçtayım" diyorsa araçta sayılır; sinyallerden biri "hayır" diyorsa araçta değil sayılır.
- Hiç sinyal yoksa durum bilinmiyor kalır ve SPEC 6.3 gereği daha kısıtlı seviye seçilir.

## Zaman çizelgesi (`tools/fake_sensors.py`, gerçek çekirdekle, `android/desk`)
Gözlenen seviye geçişleri: L0 → L1 → L2 → L3 → (10 sn histerezis) → L0. Kontroller:
- L2/L3'te telefon çizim göndermedi (BLOCKED, kaynak: telefon); gözlük de çizim almadı.
- Sürüşte onay kartı çıkmadı, otomatik reddedildi (kaynak: DRIVING).
- L3'te CRITICAL bildirim yalnızca sesle iletildi, HIGH ertelendi; L2'de HIGH sesle iletildi.
- Toplantıda LOW/NORMAL ertelendi, HIGH sesle iletildi; toplantı bitince tek "Özet" kartı geldi.

Tarayıcıdaki simülasyonda da denendi: L3'te ekran boş ve sağ üstte "Sürüş L3" yazıyor; araç durunca özet kartı geldi.

## Kalıcı günlük
Room (SQLite) kullanılıyor, kayıtlar 30 gün tutuluyor. Günlük sekmesinde tür filtresi, JSON/CSV paylaşımı ve "bugün ekran açık süresi" var. Ekran süresi `shown` kayıtlarından hesaplandığı için uygulama kapanıp açılınca korunur.

## Denenmedi
Gerçek telefonda sensörler, izin akışı, Room kalıcılığı ve gerçek araç/yürüyüş denemesi (telefon yok).
