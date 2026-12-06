# Sprint 4: Telafi, uzamsal ses, Lens Belleği (+ küçük model, Tailscale)

## Hassas sorular için yerel model (6 hassas soru, kişisel bilgilerle)
| Model | Doğru | Sıcak gecikme |
|---|---|---|
| gemma3:1b | 1/6 (çoğunda "Bilmiyorum") | ~0.15 sn |
| qwen3:1.7b | 3/6 | ~0.13 sn |
| qwen2.5:1.5b | 5/6 (fıstık alerjisi sorusunu kaçırdı) | ~0.12 sn (Florence+Whisper yüklüyken 0.5–0.9 sn) |
| **gemma4:e2b (seçilen)** | **6/6** | **0.3–0.5 sn** |

Sonuç: daha küçük modeller hızlı ama güvenlik açısından kritik soruyu (alerji) kaçırıyor. Önceki 4–9 sn'lik gecikmenin asıl nedeni modelin bellekten atılıp yeniden yüklenmesiydi. Model artık 30 dk bellekte tutuluyor (`keep_alive`) ve sunucu açılışında ısıtılıyor. Bu sayede gemma4 sıcakken 0.3–0.5 sn'de cevap veriyor. Model `GLASS_LOCAL_MODEL` ile değiştirilebilir. Florence-2, Whisper, gemma4 ve embeddinggemma birlikte GPU'da ~6.9/8 GB kullanıyor.

## Tailscale
Sunucular yalnızca `127.0.0.1`'i dinliyor; `tailscale serve` ile yalnızca tailnet'e HTTPS üzerinden açılıyor (`tools/start_server.ps1`):
- Argus sunucusu: `https://<makine>.<tailnet>.ts.net`
- Relay ve simülasyon: `https://<makine>.<tailnet>.ts.net:8443` (telefonda `wss://...:8443`)

## Telafi ve uzamsal ses (tarayıcıda doğrulandı)
- `tunnel` profili: merkez dışı nesne ekranda gösterilmiyor; sağdaki nesne için `pan=+0.8` (sağ kulak) ve ekranın sağ kenarında ok çıkıyor. Yakın nesnede 3 kısa darbe (alan ≥ 0.25), orta yakınlıkta 2, uzakta 1. Aynı nesne için 3 sn içinde ikinci uyarı verilmiyor.
- `lowcontrast` profili: kalın çerçeve, daha büyük yazı ve kart; "Emin değilim" renkle değil kesikli çizgiyle ayırt ediliyor.
- Yanıp sönme yok; uygulama metinlerinde tıbbi iddia yok ("erişilebilirlik yardımıdır; tıbbi tedavi ya da tanı değildir").

## Lens Belleği (telefonda, Room)
- Saklananlar: nesne adı, yer, zaman, "belki". Kare yok; kişiler ve vücut parçaları kaydedilmiyor.
- Yer şu sırayla bulunuyor: nesnenin üstünde durduğu yüzey ("masada", "çalışma masasında") → seçili oda ("Mutfakta") → yakındaki büyük nesne ("laptop yanında").
- "… nerede / nereye koydum / gördüm" soruları telefonda cevaplanıyor, ağa çıkmıyor: "Masada, 14 dk önce (belki)". Bulunamazsa soru sunucudaki kişisel belleğe gidiyor.
- Saklama süresi ayarlanabiliyor (varsayılan 24 sa, en fazla 168 sa); "Hepsini sil" ve kayıt listesi var. Room şeması v1'den v2'ye geçiş (migration) ile güncellendi.
- Testler: TTL, hepsini sil, belki bayrağı, uygulama yeniden açılınca kayıtların korunması, kişilerin kaydedilmemesi, çok sözcüklü nesneler, "nerede" sorusunun ağa çıkmaması. Görüntü dosyası olmadığı kaynak koduyla test ediliyor (`NoDiskWriteSourceTest`); cihazda tarama testi (`NoImageFilesTest`) yazıldı.

## Denenmedi
Telefonda Room kalıcılığı ve göç, gerçek kulaklıkla stereo ses, Tailscale üzerinden telefon bağlantısı (telefon yok), `start_server.ps1`'in uçtan uca çalıştırılması.
