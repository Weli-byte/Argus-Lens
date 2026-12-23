package glass.app

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import glass.core.Wer

/** Mikrofon izni: yalnızca kullanıcı düğmeye bastığında istenir. */
@Composable
private fun rememberMicPermission(onGranted: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) onGranted() }
    return {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) onGranted()
        else launcher.launch(Manifest.permission.RECORD_AUDIO)
    }
}

@Composable
fun WhisperAskControls(vm: GlassViewModel) {
    var question by rememberSaveable { mutableStateOf("") }
    var recording by remember { mutableStateOf(false) }
    val speak = rememberMicPermission {
        if (vm.sttMethod == "sunucu" && recording) { vm.finishVoiceQuestion(); recording = false }
        else { vm.startVoiceQuestion(); recording = vm.sttMethod == "sunucu" && vm.recording }
    }
    Button(enabled = !vm.askBusy, onClick = speak) {
        Text(if (recording) "Bitir ve sor" else "Sesle sor (${vm.sttMethod})")
    }
    if (vm.voiceStatus.isNotEmpty()) Text(vm.voiceStatus, style = MaterialTheme.typography.bodySmall)
    OutlinedTextField(question, { question = it }, label = { Text("ya da yazın") }, modifier = Modifier.fillMaxWidth())
    OutlinedButton(enabled = !vm.askBusy, onClick = { vm.ask(question) }) { Text(if (vm.askBusy) "Soruluyor…" else "Sor") }
    if (vm.lastAnswer.isNotEmpty()) {
        Text(vm.lastAnswer)
        vm.lastRoute?.let { Text("Kaynak: $it", style = MaterialTheme.typography.bodySmall) }
        FeedbackRow(vm)
    }
    Text("Ses kaydedilmez; yalnızca soru metni işlenir.", style = MaterialTheme.typography.bodySmall)
}

/** B: tercih profili için geri bildirim (soru/cevap metni gönderilmez). */
@Composable
private fun FeedbackRow(vm: GlassViewModel) {
    if (vm.feedbackSent) { Text("Teşekkürler, tercihlerinize ekledim.", style = MaterialTheme.typography.bodySmall); return }
    var tags by remember { mutableStateOf(setOf<String>()) }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("kisa" to "Daha kısa", "uzun" to "Daha açık", "samimi" to "Samimi", "resmi" to "Resmî", "yanlis" to "Yanlış").forEach { (id, label) ->
            FilterChip(selected = id in tags, onClick = { tags = if (id in tags) tags - id else tags + id }, label = { Text(label) })
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { vm.sendFeedback(1, tags.toList()) }) { Text("👍") }
        OutlinedButton(onClick = { vm.sendFeedback(-1, tags.toList()) }) { Text("👎") }
    }
}

/** A + C: sunucudaki kişisel bilgiler ve kelime listesi. */
@Composable
fun AboutMe(vm: GlassViewModel) {
    val context = LocalContext.current
    LaunchedEffect(vm.lensUrl) { if (vm.lensUrl.isNotBlank()) vm.refreshMemory() }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Switch(vm.personalServer, { vm.togglePersonalServer(it) })
        Text("  Kişiselleştirilmiş cevaplar (Argus sunucusu)")
    }
    Text(
        "Bilgileriniz sunucuda şifreli durur; anahtarı yalnızca bu telefonda. Sağlık, adres, telefon gibi hassas " +
            "bilgiler dış yapay zekâya gönderilmez, yalnızca kendi sunucumuzdaki modelle kullanılır. Adlar dışarıya takma adla gider.",
        style = MaterialTheme.typography.bodySmall,
    )
    if (vm.memoryStatus.isNotEmpty()) Text(vm.memoryStatus, color = MaterialTheme.colorScheme.error)

    Text("Hakkımda", style = MaterialTheme.typography.titleSmall)
    var fact by remember { mutableStateOf("") }
    OutlinedTextField(fact, { fact = it }, label = { Text("ör. Hocamın adı Ayşe Yılmaz") }, modifier = Modifier.fillMaxWidth())
    OutlinedButton(onClick = { vm.addFact(fact); fact = "" }) { Text("Ekle") }
    Text("İpucu: sesle \"Bunu hatırla: ...\" diyerek de ekleyebilirsiniz.", style = MaterialTheme.typography.bodySmall)
    vm.facts.forEach { f ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${f.text}  (${f.category})", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
            Checkbox(f.sensitive, { vm.setFactSensitive(f.id, it) })
            Text("hassas", style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = { vm.deleteFact(f.id) }) { Text("Sil") }
        }
    }

    Text("Kelime listesi (ses tanıma)", style = MaterialTheme.typography.titleSmall)
    var word by remember { mutableStateOf("") }
    var isName by remember { mutableStateOf(true) }
    OutlinedTextField(word, { word = it }, label = { Text("ör. Hoca, Ayşe, ders adı") }, modifier = Modifier.fillMaxWidth())
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(isName, { isName = it }); Text("Kişi adı")
        OutlinedButton(onClick = { vm.addVocab(word, isName); word = "" }) { Text("Ekle") }
    }
    vm.vocabItems.forEach { v ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(v.word + if (v.isName) " (ad)" else "", modifier = Modifier.weight(1f))
            TextButton(onClick = { vm.deleteVocab(v.id) }) { Text("Sil") }
        }
    }

    if (vm.profileRules.isNotEmpty()) {
        Text("Öğrenilen tercihler", style = MaterialTheme.typography.titleSmall)
        vm.profileRules.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = {
            vm.exportMemory { j ->
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("argus-bilgilerim", j))
            }
        }) { Text("Dışa aktar (panoya)") }
        OutlinedButton(onClick = vm::deleteAllMemory) { Text("Hepsini sil") }
    }
}

@Composable
fun ListeningModeControls(vm: GlassViewModel) {
    Text(
        if (vm.listeningMode) "Rızalı mod AÇIK: yanınızdakilerin sesi de işlenebilir."
        else "Rızalı mod kapalı: yalnızca sizin sorduğunuz sorular dinlenir.",
        color = if (vm.listeningMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(enabled = !vm.listeningMode, onClick = vm::requestListeningMode) { Text("Aç (gözlükte onay)") }
        OutlinedButton(enabled = vm.listeningMode, onClick = vm::stopListeningMode) { Text("Kapat") }
    }
    Text("Açmadan önce yanınızdakilere bilgi verin. Gözlükte pinch olmadan açılmaz.", style = MaterialTheme.typography.bodySmall)
}

@Composable
fun AiSettings(vm: GlassViewModel) {
    Text("Sağlayıcı")
    listOf("otomatik" to "Otomatik (sırayla dene)", "gemini" to "Gemini", "openai" to "OpenAI", "claude" to "Claude").forEach { (id, label) ->
        RadioRow(vm.providerChoice == id, label) { vm.setProvider(id) }
    }
    GlassViewModel.PROVIDERS.forEach { id -> KeyField(vm, id) }
    var model by remember { mutableStateOf(vm.geminiModel) }
    OutlinedTextField(model, { model = it }, label = { Text("Gemini modeli") }, modifier = Modifier.fillMaxWidth())
    OutlinedButton(onClick = { vm.updateGeminiModel(model) }) { Text("Modeli kaydet") }
    Text(
        "Anahtar telefonda şifreli saklanır, ekranda ve günlükte gösterilmez. Anahtar yoksa demo cevabı verilir.",
        style = MaterialTheme.typography.bodySmall,
    )
}

@Composable
private fun KeyField(vm: GlassViewModel, id: String) {
    var value by remember { mutableStateOf("") }
    val saved = vm.keysSaved[id] == true
    val name = when (id) { "gemini" -> "Gemini"; "openai" -> "OpenAI"; else -> "Claude" }
    OutlinedTextField(
        value, { value = it },
        label = { Text("$name API anahtarı" + if (saved) " (kayıtlı)" else "") },
        visualTransformation = PasswordVisualTransformation(),
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(enabled = value.isNotBlank(), onClick = { vm.saveKey(id, value); value = "" }) { Text("Kaydet") }
        if (saved) OutlinedButton(onClick = { vm.saveKey(id, "") }) { Text("Sil") }
    }
}

@Composable
fun SpeechSettings(vm: GlassViewModel) {
    listOf("telefon" to "Telefonda tanıma (Android)", "sunucu" to "Sunucuda tanıma (Whisper)").forEach { (id, label) ->
        RadioRow(vm.sttMethod == id, label) { vm.setStt(id) }
    }
    var note by remember { mutableStateOf(vm.profileNote) }
    OutlinedTextField(
        note, { note = it },
        label = { Text("Kişisel not (isteğe bağlı, ör. 'Öğrenciyim, adım Veli')") },
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedButton(onClick = { vm.updateProfileNote(note) }) { Text("Notu kaydet") }
    Text("Not yalnızca telefonda durur ve soruyla birlikte sağlayıcıya gönderilir.", style = MaterialTheme.typography.bodySmall)
}

@Composable
fun BenchTool(vm: GlassViewModel) {
    Button(enabled = !vm.benchRunning, onClick = vm::runBench) { Text(if (vm.benchRunning) "Çalışıyor…" else "20 soruyu karşılaştır") }
    vm.benchRows.takeLast(40).forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
}

@Composable
fun WerTool(vm: GlassViewModel) {
    val context = LocalContext.current
    val i = vm.werIndex
    Text("${i + 1}/20: ${Wer.SENTENCES[i]}", style = MaterialTheme.typography.titleSmall)
    val phone = rememberMicPermission { vm.werSpeak("telefon") }
    val server = rememberMicPermission { vm.werSpeak("sunucu") }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedButton(onClick = phone) { Text("Telefon") }
        OutlinedButton(onClick = server) { Text("Sunucu (bas/bitir)") }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedButton(onClick = { vm.werMove(-1) }) { Text("Önceki") }
        OutlinedButton(onClick = { vm.werMove(1) }) { Text("Sonraki") }
    }
    listOf("telefon", "sunucu").forEach { m -> vm.werResults["$m:$i"]?.let { Text("$m: $it", style = MaterialTheme.typography.bodySmall) } }
    Text(vm.werSummary())
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("telefon", "sunucu").forEach { m ->
            OutlinedButton(onClick = {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("wer", vm.werExportJson(m)))
            }) { Text("$m sonuçlarını kopyala") }
        }
    }
}


/** Lens Belleği (telefonda): oda, saklama süresi, kayıtlar, hepsini sil. */
@Composable
fun LensMemorySettings(vm: GlassViewModel) {
    LaunchedEffect(Unit) { vm.refreshLens() }
    var room by remember { mutableStateOf(vm.lensRoom) }
    var ttl by remember { mutableStateOf(vm.lensTtlHours.toString()) }
    Text(
        "Fotoğraf saklanmaz; yalnızca nesne adı, yer ve zaman bu telefonda tutulur. Kişiler kaydedilmez.",
        style = MaterialTheme.typography.bodySmall,
    )
    OutlinedTextField(room, { room = it }, label = { Text("Şu an bulunduğum oda (ör. Mutfak)") }, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(ttl, { ttl = it.filter(Char::isDigit) }, label = { Text("Saklama süresi (saat, en fazla 168)") }, modifier = Modifier.fillMaxWidth())
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { vm.updateLensRoom(room); vm.updateLensTtl(ttl.toIntOrNull() ?: 24) }) { Text("Kaydet") }
        OutlinedButton(onClick = vm::refreshLens) { Text("Yenile") }
        OutlinedButton(onClick = vm::clearLens) { Text("Hepsini sil") }
    }
    Text("${vm.lensEntries.size} kayıt", style = MaterialTheme.typography.titleSmall)
    val fmt = remember { java.text.SimpleDateFormat("HH:mm", java.util.Locale.forLanguageTag("tr")) }
    vm.lensEntries.take(30).forEach { e ->
        Text("${fmt.format(java.util.Date(e.timeMs))}  ${e.objectName} — ${e.place}" + if (e.maybe) " (belki)" else "",
            style = MaterialTheme.typography.bodySmall)
    }
}


/** Sprint 5: serbest komut (mail taslağı / takvim / not). Eylem yalnızca gözlükte pinch ile çalışır. */
@Composable
fun CommandControls(vm: GlassViewModel) {
    var command by rememberSaveable { mutableStateOf("") }
    val speak = rememberMicPermission { vm.startVoiceCommand() }
    OutlinedTextField(command, { command = it }, label = { Text("ör. Hocaya planı gönder") }, modifier = Modifier.fillMaxWidth())
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(enabled = !vm.commandBusy, onClick = { vm.runCommand(command) }) { Text(if (vm.commandBusy) "İşleniyor…" else "Komutu çalıştır") }
        OutlinedButton(enabled = !vm.commandBusy, onClick = speak) { Text("Sesle") }
    }
    if (vm.commandStatus.isNotEmpty()) Text(vm.commandStatus, style = MaterialTheme.typography.bodySmall)
    Text(
        "Yalnızca mail taslağı, takvim ve not. Mail gönderilmez: taslak açılır, son 'Gönder' sizde.",
        style = MaterialTheme.typography.bodySmall,
    )
}

@Composable
fun NotesList(vm: GlassViewModel) {
    LaunchedEffect(Unit) { vm.refreshNotes() }
    if (vm.notes.isEmpty()) Text("Henüz not yok.", style = MaterialTheme.typography.bodySmall)
    vm.notes.forEachIndexed { i, n ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(n, modifier = Modifier.weight(1f))
            TextButton(onClick = { vm.deleteNote(i) }) { Text("Sil") }
        }
    }
}


/** Sprint 6: simülasyon (relay) / gerçek Ray-Ban Display (Meta DAT) / sahte Ray-Ban Display (gözlüksüz test). */
@Composable
fun GlassesModeControls(vm: GlassViewModel) {
    val activity = LocalContext.current as? android.app.Activity
    listOf(
        "simulasyon" to "Web simülasyonu (aktarım sunucusu)",
        "gozluk" to "Ray-Ban Display (Meta AI uygulaması gerekir)",
        "sahte" to "Sahte Ray-Ban Display (gözlüksüz test)",
    ).forEach { (id, label) ->
        RadioRow(vm.glassesMode == id, label) { vm.changeGlassesMode(id) }
    }
    if (vm.datStatus.isNotEmpty()) Text(vm.datStatus, style = MaterialTheme.typography.bodySmall)
    if (vm.glassesMode == "gozluk" && activity != null) {
        OutlinedButton(onClick = { vm.registerGlasses(activity) }) { Text("Gözlüğü kaydet (Meta AI)") }
    }
    if (vm.glassesMode == "sahte") {
        Text("Sahte bileklik (Neural Band hareketleri):", style = MaterialTheme.typography.titleSmall)
        androidx.compose.foundation.layout.Row {
            OutlinedButton(onClick = { vm.mockBand("sol") }) { Text("← Onayla") }
            OutlinedButton(onClick = { vm.mockBand("sag") }) { Text("Reddet →") }
        }
        androidx.compose.foundation.layout.Row {
            OutlinedButton(onClick = { vm.mockBand("sec") }) { Text("Seç") }
            OutlinedButton(onClick = { vm.mockBand("geri") }) { Text("Geri") }
        }
        Text("Sahte gözlüğün ekranı:", style = MaterialTheme.typography.titleSmall)
        key(vm.previewNonce) {
            androidx.compose.ui.viewinterop.AndroidView(
                factory = { ctx -> vm.glassesPreview(ctx) ?: android.widget.TextView(ctx).apply { text = "Önizleme hazırlanıyor…" } },
                modifier = Modifier.fillMaxWidth().aspectRatio(1f),
            )
        }
    }
}
