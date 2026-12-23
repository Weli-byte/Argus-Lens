package glass.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.activity.ComponentActivity
import androidx.activity.viewModels
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.FilterChip
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import glass.core.CompensationProfile
import glass.core.Importance
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    private val vm: GlassViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleDat(intent)
        setContent { GlassTheme { GlassApp(vm) } }
    }

    /** S7: ses tuşu yedek girdisi; yalnızca onay kartı açıkken ve ayar açıkken tüketilir. */
    override fun onKeyDown(keyCode: Int, event: android.view.KeyEvent): Boolean =
        vm.onVolumeKey(keyCode, event.repeatCount) || super.onKeyDown(keyCode, event)

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        handleDat(intent)
    }

    /** Meta AI uygulamasından dönen kayıt sonucu (argusglass://...). */
    private fun handleDat(intent: android.content.Intent?) {
        if (intent?.data?.scheme != "argusglass") return
        runCatching {
            com.meta.wearable.dat.core.Wearables.initialize(this)
            com.meta.wearable.dat.core.Wearables.handleIntent(intent) { }
        }
    }

    // Sensörler yalnızca uygulama ön plandayken çalışır (SPEC S3: "yalnızca ön planda ve izinle").
    override fun onStart() { super.onStart(); vm.onForeground() }
    override fun onStop() { vm.onBackground(); super.onStop() }
}

@Composable
fun GlassApp(vm: GlassViewModel = viewModel()) {
    var tab by remember { mutableIntStateOf(0) }
    // Histerezis, onay zaman aşımı ve ertelenen özet için saniyelik tik.
    LaunchedEffect(Unit) {
        while (true) { delay(1_000); vm.tick() }
    }
    Scaffold(containerColor = MaterialTheme.colorScheme.background) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            Text(
                "Argus Glass",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(16.dp),
            )
            TabRow(selectedTabIndex = tab) {
                listOf("Kumanda", "Ayarlar", "Günlük").forEachIndexed { i, t ->
                    Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t) })
                }
            }
            when (tab) {
                0 -> ControlTab(vm)
                1 -> SettingsTab(vm)
                else -> LogTab(vm)
            }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
private fun ControlTab(vm: GlassViewModel) {
    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text(
            if (vm.connected) "Gözlük bağlı · Sürüş: ${vm.driving}" else "Gözlük bağlı değil · Sürüş: ${vm.driving}",
            color = if (vm.connected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Section("Görü (Argus Lens)") {
            VisionControls(vm)
        }
        Section("Bildirim (Dikkat Bütçesi)") {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(Importance.LOW to "Düşük", Importance.NORMAL to "Normal", Importance.HIGH to "Yüksek", Importance.CRITICAL to "Kritik")
                    .forEach { (imp, label) -> OutlinedButton(onClick = { vm.sendNotification(imp) }) { Text(label) } }
            }
        }
        Section("Komut (onaylı eylem)") {
            CommandControls(vm)
        }
        Section("Notlarım") {
            NotesList(vm)
        }
        Section("Fısılda-Sor") {
            WhisperAskControls(vm)
        }
        Section("Rızalı mod") {
            ListeningModeControls(vm)
        }
        Section("Bağlam (sürüş ve toplantı)") {
            ContextControls(vm)
        }
        if (vm.notices.isNotEmpty()) Section("Bildirimler") {
            vm.notices.take(5).forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

@Composable
private fun VisionControls(vm: GlassViewModel) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val askCamera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        granted = ok
        if (!ok) vm.cameraDenied()
    }
    LaunchedEffect(granted) { if (granted) vm.bindCamera(owner) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            val bytes = try {
                context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            } catch (e: Exception) {
                null
            }
            vm.sendPicked(bytes)
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(enabled = !vm.visionBusy, onClick = {
            if (granted) vm.captureAndSend() else askCamera.launch(Manifest.permission.CAMERA)
        }) { Text("Fotoğraf çek ve gönder") }
    }
    OutlinedButton(enabled = !vm.visionBusy, onClick = {
        pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }) { Text("Galeriden fotoğraf gönder (test)") }
    if (vm.visionStatus.isNotEmpty()) Text(vm.visionStatus, style = MaterialTheme.typography.bodySmall)
    Text("Fotoğraf kaydedilmez; yalnızca tespit için sunucuya gider.", style = MaterialTheme.typography.bodySmall)
    OutlinedButton(onClick = vm::sendKitchenDemo) { Text("Örnek mutfak sahnesi (sahte veri)") }
}

@Composable
private fun SettingsTab(vm: GlassViewModel) {
    var lens by remember { mutableStateOf(vm.lensUrl) }
    var url by remember { mutableStateOf(vm.relayUrl) }
    var code by remember { mutableStateOf(vm.room) }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
        Section("Gözlük bağlantısı") {
            GlassesModeControls(vm)
        }
        Section("Gözlük simülasyonu (aktarım)") {
            OutlinedTextField(url, { url = it }, label = { Text("Aktarım adresi (ör. ws://192.168.1.20:8765)") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(code, { code = it }, label = { Text("Oda kodu") }, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { vm.updateConnection(url, code); vm.connect() }) { Text("Bağlan") }
                OutlinedButton(onClick = vm::disconnect) { Text("Bağlantıyı kes") }
            }
        }
        Section("Lens Belleği") {
            LensMemorySettings(vm)
        }
        Section("Kişiselleştirme") {
            AboutMe(vm)
        }
        Section("Yapay zekâ") {
            AiSettings(vm)
        }
        Section("Konuşma ve kişisel not") {
            SpeechSettings(vm)
        }
        Section("Sağlayıcı karşılaştırma") {
            BenchTool(vm)
        }
        Section("Konuşma tanıma testi (WER)") {
            WerTool(vm)
        }
        Section("Argus Lens sunucusu") {
            OutlinedTextField(lens, { lens = it }, label = { Text("Sunucu adresi (ör. http://192.168.1.20:8095)") }, modifier = Modifier.fillMaxWidth())
            Button(onClick = { vm.updateLensUrl(lens) }) { Text("Kaydet") }
        }
        Section("Onay girdisi") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(vm.volumeKeys, { vm.toggleVolumeKeys(it) }); Spacer(Modifier.padding(4.dp)); Text("Ses tuşlarıyla onay")
            }
            Text(
                "Onay kartı açıkken: ses açma = onayla, ses kısma = reddet. Kart yokken tuşlar sesi değiştirir.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Section("Telafi profili") {
            listOf(
                CompensationProfile.OFF to "Kapalı",
                CompensationProfile.TUNNEL to "Tünel görüş (kenardakiler sesle)",
                CompensationProfile.LOWCONTRAST to "Düşük kontrast (büyük yazı, kalın çerçeve)",
            ).forEach { (p, label) ->
                RadioRow(vm.profile == p, label) { vm.setCompensation(p) }
            }
            Text(
                "Telafi modu bir erişilebilirlik yardımıdır; tıbbi tedavi ya da tanı değildir.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Section("Sürüş") {
            Text(
                "Sürüşte ekran kapanır ve yalnızca önemli sesler iletilir. Amaç dikkat dağınıklığını azaltmaktır; " +
                    "kaza önleme vaadi yoktur.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun ContextControls(vm: GlassViewModel) {
    val askPerms = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { vm.sensorPermissionsChanged() }
    Row(verticalAlignment = Alignment.CenterVertically) {
        RadioRow(vm.sensorMode == "otomatik", "Otomatik (sensörler)") { vm.changeSensorMode("otomatik") }
        RadioRow(vm.sensorMode == "elle", "Elle") { vm.changeSensorMode("elle") }
    }
    if (vm.sensorMode == "otomatik") {
        OutlinedButton(onClick = { askPerms.launch(AndroidSensors.PERMISSIONS) }) { Text("Sensör izinlerini ver") }
        Text(vm.sensorInfo, style = MaterialTheme.typography.bodySmall)
        Text(
            "Konum, hareket, Bluetooth araç kiti ve takvim (yalnızca 'şu an meşgul mü') kullanılır; hiçbiri saklanmaz ya da gönderilmez.",
            style = MaterialTheme.typography.bodySmall,
        )
    } else {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(vm.inVehicle, { vm.setSensors(vehicle = it) }); Spacer(Modifier.padding(4.dp)); Text("Araçtayım")
        }
        Text("Hız: ${vm.speedKmh.toInt()} km/s")
        Slider(vm.speedKmh, { vm.setSensors(speed = it) }, valueRange = 0f..120f)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(vm.inMeeting, { vm.setSensors(meeting = it) }); Spacer(Modifier.padding(4.dp)); Text("Toplantıdayım")
        }
    }
    Text("Seviye: ${vm.driving}  (L2/L3'te ekran kapalı)", color = MaterialTheme.colorScheme.primary)
}

@Composable
private fun LogTab(vm: GlassViewModel) {
    val context = LocalContext.current
    val fmt = remember { SimpleDateFormat("dd.MM HH:mm:ss", Locale.forLanguageTag("tr")) }
    var kinds by remember { mutableStateOf(setOf<String>()) }
    val labels = listOf("ATTENTION" to "Dikkat", "DRIVING" to "Sürüş", "BLOCKED" to "Engellenen", "CONSENT" to "Onay", "SHOWN" to "Ekran")
    fun share(text: String, type: String) {
        val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType(type).putExtra(android.content.Intent.EXTRA_TEXT, text)
        context.startActivity(android.content.Intent.createChooser(send, "Günlüğü paylaş"))
    }
    Column(Modifier.padding(16.dp)) {
        Text("Bugün ekran açık süresi: ${vm.screenOnMsToday / 1000} sn")
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            labels.forEach { (k, l) ->
                FilterChip(selected = k in kinds, onClick = { kinds = if (k in kinds) kinds - k else kinds + k }, label = { Text(l) })
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(onClick = { share(vm.auditExport("json", kinds), "application/json") }) { Text("JSON") }
            OutlinedButton(onClick = { share(vm.auditExport("csv", kinds), "text/csv") }) { Text("CSV") }
            OutlinedButton(onClick = vm::clearAudit) { Text("Temizle") }
        }
        Text("Pilot ölçümleri (anonim: yalnızca sayılar ve süreler)", style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(onClick = vm::startPilotSession) { Text("Oturumu başlat") }
            OutlinedButton(onClick = { vm.savePilotMetrics() }) { Text("Kaydet") }
            OutlinedButton(onClick = { share(vm.pilotJson(), "application/json") }) { Text("Paylaş") }
        }
        if (vm.pilotStatus.isNotEmpty()) Text(vm.pilotStatus, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(8.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(vm.auditEntries.filter { kinds.isEmpty() || it.kind.name in kinds }) { e ->
                Text(
                    "${fmt.format(Date(e.timeMs))}  ${labels.toMap()[e.kind.name] ?: e.kind}  ${e.decision}  ${e.summary}" + (e.how?.let { "  ($it)" } ?: ""),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}
