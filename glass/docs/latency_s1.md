# Sprint 1 gecikme raporu

- Fotoğraf sayısı: 30 (ilk istek ısınma, dahil değil)
- Ölçüm yolu: bilgisayar -> /glasses/describe -> cevap -> relay -> gözlük istemcisi

| Ölçü | p50 (ms) | p95 (ms) |
|---|---|---|
| Toplam (hedef p50 <= 3000) | 1305 | 2732 |
| HTTP gidiş-dönüş | 1303 | 2724 |
| Model (sunucu içi) | 1288 | 2714 |

- Kare başına ortalama nesne: 11.1; Glass Box eşiğini (0.60) geçen oran: 0.54
- Hedef karşılandı mı: evet
- Ölçülmeyen: gerçek telefonun kamera/ağ süresi (Wi-Fi) ve gözlük ekranına çizim süresi.
