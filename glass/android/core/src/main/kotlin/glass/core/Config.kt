package glass.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Tüm sayısal kurallar burada (SPEC 6: "sayılar ayar dosyasında tutulur, kodun içine gömülmez").
 * Varsayılanlar SPEC'teki başlangıç değerleridir; `glass/shared/config.json` ile ezilebilir.
 */
@Serializable
data class GlassConfig(
    // 6.1 Glass Box
    val glassBoxThreshold: Double = 0.60,
    val glassBoxMinGap: Double = 0.10,
    // 6.3 Sürüş
    val walkingSpeedKmh: Double = 7.0,
    val fastVehicleSpeedKmh: Double = 30.0,
    val drivingDowngradeHoldMs: Long = 10_000,
    /** L2'de sesle iletilecek en düşük önem; altı ertelenir. */
    val l2MinAudioImportance: Importance = Importance.HIGH,
    // 6.2 Dikkat Bütçesi
    val maxScreenOnsPerHour: Int = 6,
    val nightStartHour: Int = 23,
    val nightEndHour: Int = 7,
    val deferSummaryMaxItems: Int = 3,
    // 6.4 Onay
    val consentTimeoutS: Int = 20,
    /** Sprint 7: onay kartının ilk bu kadar ms'inde gelen pinch yok sayılır (kazara tetik). */
    val consentPinchGuardMs: Long = 600,
    // 6.5 Telafi
    val tunnelCenterMin: Double = 0.25,
    val tunnelCenterMax: Double = 0.75,
    val earconCooldownMs: Long = 3_000,
    val nearBoxArea: Double = 0.25,
    // 6.6 Lens Belleği
    val lensMemoryTtlMs: Long = 24L * 60 * 60 * 1000,
    // 6.8 Sağlayıcılar
    val providerTimeoutMs: Long = 8_000,
    /**
     * gemini-2.0-flash 1 Haziran 2026'da kapatıldı (Google deprecations). Ölçüm (S2): 3.5-flash-lite ~0.9 sn ama
     * Türkçe harfleri sık atlıyor; 3.6-flash (MINIMAL) ~1.3 sn ve Türkçesi doğru. Bkz. glass/docs/S2_RAPOR.md.
     */
    val defaultModels: Map<String, String> = mapOf(
        "openai" to "gpt-4o-mini",
        "gemini" to "gemini-3.1-flash-lite",
        "claude" to "claude-haiku-5-5",
    ),
    /**
     * Ücretsiz katman: her modelin ayrı kotası var. Sırayla denenir; 429 (kota) alan model
     * `rateLimitCooldownMs` boyunca atlanır. Ölçüm (6 Aralık 2026): 3.1-flash-lite ~1 sn, Türkçesi doğru.
     */
    val geminiModels: List<String> = listOf("gemini-3.1-flash-lite", "gemini-3.5-flash-lite", "gemini-3.6-flash"),
    val rateLimitCooldownMs: Long = 600_000,
    /** Gemini 3.x düşünme seviyesi; gözlükte gecikme için en düşük. */
    val geminiThinkingLevel: String = "MINIMAL",
    /** Düşünme token'ları da bu sınırdan yer; düşük tutulursa cevap yarıda kesilir. */
    val providerMaxTokens: Int = 512,
    // 6.12 Ekran
    val maxCardLines: Int = 3,
    val maxLineChars: Int = 28,
    val walkingMaxCardLines: Int = 1,
    val maxBoxesPerFrame: Int = 5,
    val infoCardMs: Long = 4_000,
) {
    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        fun fromJson(text: String): GlassConfig = json.decodeFromString(serializer(), text)
    }
}
