# Sprint 1 — Gerçek görü: ölçümler ve notlar

## Güven nasıl üretiliyor
Florence-2 hazır güven vermez. Üretilen çıktı modele bir kez daha verilir (öğretmen zorlaması), her token'ın olasılığı alınır:

- **etiket güveni**: nesne adı token'larının olasılıklarının geometrik ortalaması
- **kutu güveni**: kutunun 4 konum token'ının (±2 kutucuk komşuluk) olasılıklarının geometrik ortalaması (Argus Lens'in mevcut yöntemi)
- **conf = etiket × kutu**. Sabit ya da uydurma değer yok; model yüklenemezse uç nokta 503 döner.

Kod: `glass/server/lens_detector.py`.

## Ölçüm (30 COCO val2017 fotoğrafı, RTX 4070 Laptop, CUDA)

| | p10 | p50 | p90 |
|---|---|---|---|
| conf | 0.21 | 0.63 | 0.90 |
| etiket güveni | 0.27 | 0.79 | 0.98 |
| kutu güveni | 0.60 | 0.86 | 0.99 |

333 tespitin 181'i (%54) Glass Box eşiğini (0.60) geçiyor. Örnek: net uçaklar 0.99, uzaktaki küçük tekneler 0.13–0.15 ("Emin değilim").

**Ölçülmedi:** güvenin doğrulukla uyumu (kalibrasyon). Bunun için etiketli veri (COCO anotasyonları) ile karşılaştırma gerekir; Sprint 1 sonu karar noktasında yapılması önerilir.

## Gecikme (`tools/latency_report.py`, bkz. `latency_s1.md`)

| | p50 | p95 |
|---|---|---|
| Toplam (fotoğraf → cevap → relay → gözlük istemcisi) | 1305 ms | 2732 ms |
| Model (sunucu içi) | 1288 ms | 2714 ms |

Hedef p50 ≤ 3 sn: **karşılandı**. Not: Windows'ta `localhost` önce IPv6 denediği için her istek ~2 sn gecikiyordu; araçlar `127.0.0.1` kullanır. Telefon yerel ağ IP'si ile bağlandığında bu sorun yoktur.

## Port raporu (düzeltilmedi, karar senin)

| Yer | Port |
|---|---|
| `main.py:469` (`uvicorn.run`) | 8090 |
| `detect_server.py:9, 683` | 8000 |
| `CLAUDE.md:8, 16, 23` | 8000 yazıyor |
| `Dockerfile:21`, `docker-compose.yml:7, 22` | 8000 |
| `deployment/edge_docker_compose.yml:34, 44`, `deployment/multi_node_compose.yml:19, 59, 74, 84` | 8000 |
| `frontend/src/lib/config.ts:3, 7`, `frontend/src/app/api/auth/refresh/route.ts:11` | 8090 (ortam değişkeni ile değişebilir) |
| `frontend/.../chat/page.tsx:103, 120, 180, 266`, `profile/page.tsx:55, 71, 100, 118, 151`, `vitals/page.tsx:71`, `hooks/useVitalStream.ts:24, 39` | sabit `127.0.0.1:8090` |
| `AUTH.md:144, 155`, `GOOGLE-APPLE-KURULUM.md:76`, `frontend/LANDING.md:294, 309` | 8090 ve 8000 karışık |

Çelişki: `main.py` 8090'da çalışıyor; Docker, `detect_server.py` ve `CLAUDE.md` 8000 diyor. Ön yüzün bir kısmı ortam değişkeninden okuyor, bir kısmı sabit `127.0.0.1:8090` kullanıyor.

Glass görü sunucusu: `GLASS_LENS_PORT` (varsayılan 8095), `GLASS_LENS_HOST` (varsayılan 0.0.0.0).

## Önceden var olan sorun
Bu klonda `python main.py` açılmıyor: `ModuleNotFoundError: No module named 'models'`. `models/` klasörü kök `.gitignore` içinde olduğu için depoya hiç girmemiş. Glass satırı eklenmeden önce de aynı hata alınıyor. Bu yüzden görü uç noktası ayrıca kendi sunucusuyla çalışır: `py -3.14 -m glass.server.glasses_api`.
