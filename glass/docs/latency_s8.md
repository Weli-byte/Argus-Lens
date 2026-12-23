# Sprint 8 pilot provası: gecikme (Senaryo A)

- Fotoğraf sayısı: 30 (ilk istek ısınma, dahil değil)
- Ölçüm yolu: bilgisayar -> /glasses/describe -> cevap -> relay -> gözlük istemcisi

| Ölçü | p50 (ms) | p95 (ms) |
|---|---|---|
| Toplam (hedef p50 <= 3000) | 1331 | 2660 |
| HTTP gidiş-dönüş | 1329 | 2655 |
| Model (sunucu içi) | 1324 | 2638 |

- Kare başına ortalama nesne: 11.1; Glass Box eşiğini (0.60) geçen oran: 0.54
- Hedef karşılandı mı: evet
- Ölçülmeyen: gerçek telefonun kamera/ağ süresi (Wi-Fi) ve gözlük ekranına çizim süresi.
