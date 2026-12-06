package glass.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Looper
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import com.google.android.gms.location.ActivityRecognition
import com.google.android.gms.location.ActivityTransition
import com.google.android.gms.location.ActivityTransitionRequest
import com.google.android.gms.location.ActivityTransitionResult
import com.google.android.gms.location.DetectedActivity
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import glass.core.SensorReadings

/**
 * Telefon sensörleri (SPEC S3). Yalnızca uygulama ön plandayken ve izin verilmişse çalışır; değer yoksa null.
 * - Konum hızı: FusedLocation (15 sn'den eski ölçüm geçersiz)
 * - Araçta mı: Activity Recognition (IN_VEHICLE giriş/çıkış) + Bluetooth araç kiti bağlantısı
 * - Toplantı: takvimde şu an "meşgul" bir etkinlik var mı (yalnızca evet/hayır; başlık okunmaz)
 * Konum ya da takvim içeriği hiçbir yere gönderilmez ve saklanmaz.
 */
class AndroidSensors(private val context: Context) {
    @Volatile private var speedKmh: Double? = null
    @Volatile private var speedAtMs = 0L
    @Volatile private var activityInVehicle: Boolean? = null
    @Volatile private var bluetoothCar: Boolean? = null
    @Volatile private var calendarMeeting: Boolean? = null
    private var started = false

    private val fused by lazy { LocationServices.getFusedLocationProviderClient(context) }
    private val locationCb = object : LocationCallback() {
        override fun onLocationResult(r: LocationResult) {
            val loc = r.lastLocation ?: return
            if (loc.hasSpeed()) { speedKmh = loc.speed * 3.6; speedAtMs = System.currentTimeMillis() }
        }
    }
    private val action = context.packageName + ".ACTIVITY_TRANSITION"
    private val activityReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            if (!ActivityTransitionResult.hasResult(intent)) return
            val last = ActivityTransitionResult.extractResult(intent)?.transitionEvents?.lastOrNull() ?: return
            if (last.activityType == DetectedActivity.IN_VEHICLE) {
                activityInVehicle = last.transitionType == ActivityTransition.ACTIVITY_TRANSITION_ENTER
            }
        }
    }
    private val pending by lazy {
        PendingIntent.getBroadcast(context, 7, Intent(action).setPackage(context.packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
    }
    private val btProxies = mutableMapOf<Int, BluetoothProfile>()

    fun has(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED
    val hasLocation get() = has(Manifest.permission.ACCESS_FINE_LOCATION) || has(Manifest.permission.ACCESS_COARSE_LOCATION)
    val hasActivity get() = has(Manifest.permission.ACTIVITY_RECOGNITION)
    val hasBluetooth get() = if (Build.VERSION.SDK_INT >= 31) has(Manifest.permission.BLUETOOTH_CONNECT) else true
    val hasCalendar get() = has(Manifest.permission.READ_CALENDAR)

    @SuppressLint("MissingPermission")
    fun start() {
        if (started) return
        started = true
        if (hasLocation) runCatching {
            fused.requestLocationUpdates(LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 2_000).build(), locationCb, Looper.getMainLooper())
        }
        if (hasActivity) runCatching {
            ContextCompat.registerReceiver(context, activityReceiver, IntentFilter(action), ContextCompat.RECEIVER_NOT_EXPORTED)
            val transitions = listOf(ActivityTransition.ACTIVITY_TRANSITION_ENTER, ActivityTransition.ACTIVITY_TRANSITION_EXIT).map {
                ActivityTransition.Builder().setActivityType(DetectedActivity.IN_VEHICLE).setActivityTransition(it).build()
            }
            ActivityRecognition.getClient(context).requestActivityTransitionUpdates(ActivityTransitionRequest(transitions), pending)
        }
        if (hasBluetooth) runCatching {
            val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
            listOf(BluetoothProfile.HEADSET, BluetoothProfile.A2DP).forEach { profile ->
                adapter?.getProfileProxy(context, object : BluetoothProfile.ServiceListener {
                    override fun onServiceConnected(p: Int, proxy: BluetoothProfile) { btProxies[p] = proxy }
                    override fun onServiceDisconnected(p: Int) { btProxies.remove(p) }
                }, profile)
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun stop() {
        if (!started) return
        started = false
        runCatching { fused.removeLocationUpdates(locationCb) }
        if (hasActivity) runCatching {
            ActivityRecognition.getClient(context).removeActivityTransitionUpdates(pending)
            context.unregisterReceiver(activityReceiver)
        }
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
        btProxies.forEach { (p, proxy) -> runCatching { adapter?.closeProfileProxy(p, proxy) } }
        btProxies.clear()
    }

    /** Yavaş değişen kaynakları yokla (Bluetooth, takvim). Ana iş parçacığında birkaç sn'de bir çağrılır. */
    @SuppressLint("MissingPermission")
    fun poll() {
        bluetoothCar = if (!hasBluetooth || btProxies.isEmpty()) null else runCatching {
            btProxies.values.flatMap { it.connectedDevices }.any {
                it.bluetoothClass?.deviceClass in setOf(BluetoothClass.Device.AUDIO_VIDEO_CAR_AUDIO, BluetoothClass.Device.AUDIO_VIDEO_HANDSFREE)
            }
        }.getOrNull()
        calendarMeeting = if (!hasCalendar) null else runCatching { meetingNow() }.getOrNull()
    }

    private fun meetingNow(): Boolean {
        val now = System.currentTimeMillis()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
            android.content.ContentUris.appendId(it, now - 1)
            android.content.ContentUris.appendId(it, now + 1)
        }.build()
        val sel = "${CalendarContract.Instances.ALL_DAY}=0 AND ${CalendarContract.Instances.AVAILABILITY}=${CalendarContract.Instances.AVAILABILITY_BUSY}" +
            " AND ${CalendarContract.Instances.SELF_ATTENDEE_STATUS}!=${CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED}"
        // Yalnızca kimlik sütunu okunur: başlık, yer, katılımcı okunmaz.
        context.contentResolver.query(uri, arrayOf(CalendarContract.Instances._ID), sel, null, null)?.use { return it.count > 0 }
        return false
    }

    fun readings(manualInVehicle: Boolean?, manualMeeting: Boolean?): SensorReadings {
        val fresh = speedKmh?.takeIf { System.currentTimeMillis() - speedAtMs < 15_000 }
        return SensorReadings(
            locationSpeedKmh = fresh,
            activityInVehicle = activityInVehicle,
            bluetoothCar = bluetoothCar,
            calendarMeeting = calendarMeeting,
            manualInVehicle = manualInVehicle,
            manualMeeting = manualMeeting,
            vehicleSensorsAvailable = hasActivity || hasBluetooth,
            locationAvailable = hasLocation,
        )
    }

    companion object {
        val PERMISSIONS: Array<String> = buildList {
            add(Manifest.permission.ACCESS_FINE_LOCATION); add(Manifest.permission.ACCESS_COARSE_LOCATION)
            add(Manifest.permission.ACTIVITY_RECOGNITION); add(Manifest.permission.READ_CALENDAR)
            if (Build.VERSION.SDK_INT >= 31) add(Manifest.permission.BLUETOOTH_CONNECT)
        }.toTypedArray()
    }
}
