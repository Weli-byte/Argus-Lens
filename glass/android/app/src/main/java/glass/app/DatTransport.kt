package glass.app

import android.app.Activity
import android.content.Context
import android.view.View
import com.meta.wearable.dat.core.Wearables
import com.meta.wearable.dat.core.selectors.AutoDeviceSelector
import com.meta.wearable.dat.core.session.DeviceSession
import com.meta.wearable.dat.core.session.DeviceSessionState
import com.meta.wearable.dat.core.types.RegistrationState
import com.meta.wearable.dat.display.Display
import com.meta.wearable.dat.display.addDisplay
import com.meta.wearable.dat.display.types.DisplayConfiguration
import com.meta.wearable.dat.display.views.ButtonStyle
import com.meta.wearable.dat.display.views.ContentScope
import com.meta.wearable.dat.display.views.Direction
import com.meta.wearable.dat.display.views.IconName
import com.meta.wearable.dat.display.views.TextColor
import com.meta.wearable.dat.display.views.TextStyle
import com.meta.wearable.dat.inputs.addInputs
import com.meta.wearable.dat.inputs.types.InputEvent
import com.meta.wearable.dat.inputs.types.InputSource
import com.meta.wearable.dat.inputs.types.InputsConfiguration
import com.meta.wearable.dat.inputs.types.NavDirection
import com.meta.wearable.dat.mockdevice.MockDeviceKit
import com.meta.wearable.dat.mockdevice.api.GlassesModel
import com.meta.wearable.dat.mockdevice.api.MockDeviceKitConfig
import com.meta.wearable.dat.mockdevice.api.MockGlasses
import glass.core.ConsentFocus
import glass.core.Gesture
import glass.core.NavDir
import glass.core.GlassesRuntime
import glass.core.Msg
import glass.core.Screen
import glass.core.Transport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Gerçek Ray-Ban Display aktarımı (Meta Wearables Device Access Toolkit 1.1.0).
 *
 * Gözlükte bizim kodumuz çalışmaz: telefon, gözlük kurallarını (`GlassesRuntime`, web simülasyonuyla aynı) uygular ve
 * çıkan ekranı DAT'ın bileşenleriyle çizer. Kit serbest konumlu çizim sunmadığı için tespitler kutu yerine liste olarak
 * gösterilir. Girdi: Neural Band / dokunmatik "seç" = pinch, "geri" = çift pinch (Inputs modülü yalnızca dev/beta kanalda);
 * ayrıca onay kartında "Onayla / Reddet" düğmeleri her kanalda çalışır.
 *
 * `mock = true`: MockDeviceKit ile sahte Ray-Ban Display; gözlük olmadan uçtan uca deneme ve uygulama içi önizleme.
 */
class DatTransport(
    private val context: Context,
    private val onStatus: (String) -> Unit,
    private val onDisconnected: () -> Unit,
) : Transport {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var listener: (Msg) -> Unit = {}
    private val screen = MutableStateFlow<Screen>(Screen.Empty)
    private val audio = GlassAudio(context)
    private var session: DeviceSession? = null
    private var display: Display? = null
    private var jobs = mutableListOf<Job>()
    var mockGlasses: MockGlasses? = null
        private set

    private val runtime = GlassesRuntime(
        clock = System::currentTimeMillis,
        reply = { m -> listener(m) },
        render = { s -> screen.value = s },
        audio = { m -> audio.play(m) },
    )

    override var connected: Boolean = false
        private set

    override fun send(msg: Msg) = runtime.receive(msg)
    override fun setListener(listener: (Msg) -> Unit) { this.listener = listener }

    /** Uygulama içi önizleme (yalnızca sahte gözlükte). */
    fun previewView(ctx: Context): View? {
        val v = mockGlasses?.services?.display?.createPreviewView(ctx) ?: return null
        // Önizleme yalnızca açıldıktan sonra gelen içeriği gösterir: mevcut ekranı yeniden gönder.
        scope.launch { delay(800); display?.let { render(it, screen.value) } }
        return v
    }

    fun start(mock: Boolean) {
        stop()
        Wearables.initialize(context) // ikinci çağrı ALREADY_INITIALIZED döner; sorun değil
        if (mock) {
            val kit = MockDeviceKit.getInstance(context)
            kit.enable(MockDeviceKitConfig(true, true, true))
            kit.pairGlasses(GlassesModel.META_RAYBAN_DISPLAY).onSuccess { g ->
                g.powerOn(); g.don(); g.unfold()
                mockGlasses = g
            }.onFailure { _, _ -> onStatus("Sahte gözlük oluşturulamadı.") }
        }
        jobs += scope.launch {
            Wearables.registrationState.collect { st ->
                when (st) {
                    RegistrationState.REGISTERED -> if (session == null) openSession()
                    RegistrationState.AVAILABLE -> onStatus("Meta AI uygulamasında kayıt gerekli: 'Gözlüğü kaydet'e basın.")
                    RegistrationState.UNAVAILABLE -> onStatus("Meta AI uygulaması bulunamadı ya da geliştirici modu kapalı.")
                    else -> onStatus("Kayıt: $st")
                }
            }
        }
        jobs += scope.launch {
            while (true) { runtime.tick(); delay(250) }
        }
    }

    /**
     * Sahte bileklik (yalnızca sahte gözlükte): MockDeviceKit girişleri gerçek DAT giriş yolundan
     * (`addInputs` -> InputEvent) geçer; bileklik hareketleri gözlüksüz uçtan uca denenir.
     */
    fun mockBand(action: String) {
        val input = mockGlasses?.services?.input ?: return
        val src = InputSource.NEURAL_BAND
        when (action) {
            "sol" -> input.navLeft(src)
            "sag" -> input.navRight(src)
            "sec" -> input.select(src)
            "geri" -> input.back(src)
        }
    }

    /** Gerçek gözlük için Meta AI uygulamasında kayıt akışını başlatır. */
    fun register(activity: Activity) = Wearables.startRegistration(activity)

    private fun openSession() {
        Wearables.createSession(AutoDeviceSelector()).onSuccess { s ->
            session = s
            jobs += scope.launch {
                s.state.collect { st ->
                    when (st) {
                        DeviceSessionState.STARTED -> attach(s)
                        DeviceSessionState.STOPPED -> lost()
                        else -> onStatus("Oturum: $st")
                    }
                }
            }
            s.start()
        }.onFailure { e, _ -> onStatus("Oturum açılamadı: $e") }
    }

    private fun attach(s: DeviceSession) {
        if (display != null) return
        s.addDisplay(DisplayConfiguration()).onSuccess { d ->
            display = d
            connected = true
            onStatus("Ray-Ban Display bağlı")
            jobs += scope.launch { screen.collectLatest { render(d, it) } }
        }.onFailure { e, _ -> onStatus("Ekran açılamadı: $e") }
        // Bileklik/dokunmatik girdisi: yalnızca dev ve beta kanalda; yoksa ekrandaki düğmeler kullanılır.
        s.addInputs(InputsConfiguration()).onSuccess { inputs ->
            jobs += scope.launch {
                inputs.events.collect { ev ->
                    android.util.Log.i("GLASS_DAT", "girdi ${ev::class.simpleName}")
                    when (ev) {
                        // Select odaktaki düğmeye basar (onay kartında Onayla/Reddet, yoksa pinch).
                        is InputEvent.Select -> runtime.select()
                        // Gerçek gözlük Back'i henüz göndermiyor (DAT Inputs); ret için Nav + Select kullanılır.
                        is InputEvent.Back -> runtime.input(Gesture.DOUBLE_PINCH)
                        is InputEvent.Nav -> runtime.nav(
                            when (ev.direction) {
                                NavDirection.UP -> NavDir.UP
                                NavDirection.DOWN -> NavDir.DOWN
                                NavDirection.LEFT -> NavDir.LEFT
                                NavDirection.RIGHT -> NavDir.RIGHT
                            }
                        )
                        else -> {}
                    }
                }
            }
        }.onFailure { e, _ ->
            // Girdi yoksa ekrandaki düğmeler ve telefon ses tuşları kullanılır
            android.util.Log.i("GLASS_DAT", "girdi açılamadı: $e")
            onStatus("Ray-Ban Display bağlı (bileklik girdisi yok: $e)")
        }
    }

    private suspend fun render(d: Display, s: Screen) {
        val r = if (s is Screen.Empty) d.clearDisplay() else d.sendContent { build(s) }
        android.util.Log.i("GLASS_DAT", "çizim ${s::class.simpleName}: " + if (r.isSuccess) "tamam" else "hata ${r.errorOrNull()}")
    }

    /** 600x600 kuralları (SPEC 6.12): başlık + en fazla 3 satır, büyük yazı; düşük kontrastta yalnızca birincil renk. */
    private fun ContentScope.build(s: Screen) {
        flexBox(Direction.COLUMN, 16) {
            when (s) {
                is Screen.Info -> {
                    text(s.title, TextStyle.HEADING, TextColor.PRIMARY)
                    s.lines.forEach { text(it, TextStyle.BODY, if (s.lowContrast) TextColor.PRIMARY else TextColor.SECONDARY) }
                }
                is Screen.Consent -> {
                    text(s.title, TextStyle.HEADING, TextColor.PRIMARY)
                    s.lines.forEach { text(it, TextStyle.BODY, TextColor.PRIMARY) }
                    text("${s.secondsLeft} sn", TextStyle.META, TextColor.SECONDARY)
                    // Odaktaki düğme dolu (PRIMARY), diğeri çerçeveli; bileklikte sağ/sol odağı değiştirir.
                    val yes = s.focus == ConsentFocus.APPROVE
                    button("Onayla", if (yes) ButtonStyle.PRIMARY else ButtonStyle.OUTLINE, IconName.CHECKMARK, { runtime.input(Gesture.PINCH) })
                    button("Reddet", if (yes) ButtonStyle.OUTLINE else ButtonStyle.PRIMARY, IconName.X, { runtime.input(Gesture.DOUBLE_PINCH) })
                }
                is Screen.Detections -> s.items.forEach { o ->
                    // Kesikli çerçeve yok: "Emin değilim" metin olarak ve ikincil renkle (düşük kontrastta birincil) ayırt edilir.
                    text(o.label, if (o.dashed) TextStyle.META else TextStyle.BODY,
                        if (o.dashed && !s.lowContrast) TextColor.SECONDARY else TextColor.PRIMARY)
                }
                Screen.Empty -> {}
            }
        }
    }

    private fun lost() {
        val was = connected
        connected = false
        display = null
        session = null
        if (was) { onStatus("Gözlük bağlantısı koptu"); onDisconnected() }
    }

    fun stop() {
        jobs.forEach { it.cancel() }
        jobs.clear()
        session?.stop()
        lost()
        mockGlasses = null
    }

    fun release() {
        stop()
        audio.release()
        scope.cancel()
    }
}
