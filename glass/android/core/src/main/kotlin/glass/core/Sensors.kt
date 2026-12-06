package glass.core

/** SPEC S3: Android'siz sensör arayüzü. Bilinmeyen değer null; politika null'da daha kısıtlı seviyeyi seçer. */
interface SensorProvider {
    fun speedKmh(): Double?
    fun inVehicle(): Boolean?
    fun inMeeting(): Boolean?
}

/**
 * Ham okumalar. Her kaynak için ayrı alan: izin yoksa ya da veri yoksa null.
 * - `available*`: kaynak hiç kullanılamıyorsa (izin verilmedi / cihazda yok) false.
 */
data class SensorReadings(
    val locationSpeedKmh: Double? = null,
    val activityInVehicle: Boolean? = null,
    val bluetoothCar: Boolean? = null,
    val calendarMeeting: Boolean? = null,
    /** Kullanıcının elle ayarı (null = otomatik). */
    val manualInVehicle: Boolean? = null,
    val manualMeeting: Boolean? = null,
    /** Hiçbir araç sensörü kullanılamıyorsa (izin yok) elle mod: bilinmeyen değer "araçta değil" sayılmaz, kullanıcıya sorulur. */
    val vehicleSensorsAvailable: Boolean = true,
    val locationAvailable: Boolean = true,
)

/**
 * Okumaları birleştirir.
 * Araçta mı: elle ayar > (Bluetooth araç bağlantısı VEYA Activity Recognition IN_VEHICLE) > biri "hayır" diyorsa hayır > bilinmiyor.
 * Hız: konum hızı; yoksa null. Toplantı: elle ayar > takvim > bilinmiyor.
 *
 * İzin hiç yoksa (`vehicleSensorsAvailable=false`) ve elle ayar da yoksa: SPEC 6.3 gereği bilinmiyor (null) kalır
 * ve politika kısıtlı seviyeyi seçer. Uygulama bu durumda kullanıcıdan izin ya da elle ayar ister.
 */
class SensorFusion(private val read: () -> SensorReadings) : SensorProvider {
    override fun speedKmh(): Double? {
        val r = read()
        if (r.manualInVehicle == false && r.locationSpeedKmh == null && !r.locationAvailable) return 0.0
        return r.locationSpeedKmh?.takeIf { it >= 0 }
    }

    override fun inVehicle(): Boolean? {
        val r = read()
        r.manualInVehicle?.let { return it }
        val signals = listOf(r.bluetoothCar, r.activityInVehicle)
        if (signals.any { it == true }) return true
        if (signals.any { it == false }) return false
        return null
    }

    override fun inMeeting(): Boolean? {
        val r = read()
        return r.manualMeeting ?: r.calendarMeeting
    }

    fun snapshot(): SensorSnapshot = SensorSnapshot(speedKmh(), inVehicle(), inMeeting())
}
