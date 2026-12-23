package glass.core

import java.io.File
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LensTest {
    private val sample = """
        {"objects":[
          {"name":"kettle","name_en":"kettle","translated":true,"box":[0.1,0.3,0.2,0.3],"conf":0.91},
          {"name":"fincan","name_en":"cup","translated":true,"box":[0.4,0.5,0.1,0.1],"conf":0.60},
          {"name":"şişe","name_en":"bottle","translated":true,"box":[0.7,0.4,0.1,0.2],"conf":0.42},
          {"name":"bozuk","box":[0.1,0.2,0.3],"conf":0.9},
          {"name":"taşan","box":[0.1,0.2,0.3,1.4],"conf":0.9}
        ],"ms":820,"model":"florence2","extra":1}
    """.trimIndent()

    @Test fun parsesAndDropsMalformedBoxes() {
        val r = LensResult.parse(sample)!!
        assertEquals(820, r.ms)
        assertEquals(listOf("kettle", "fincan", "şişe"), r.toRawDetections().map { it.candidates.single().name })
    }

    @Test fun badBodyIsNull() {
        assertNull(LensResult.parse("<html>502</html>"))
        assertNull(LensResult.parse("""{"detail":"Görü modeli şu an hazır değil."}"""))
    }

    private fun engine(): Pair<GlassEngine, FakeTransport> {
        val tr = FakeTransport()
        return GlassEngine(tr, {}, clock = { 12 * 3_600_000L }, zone = ZoneOffset.UTC) to tr
    }

    @Test fun realResultGoesThroughGlassBoxThreshold() {
        val (e, tr) = engine()
        assertEquals(3, e.onLensResponse(sample))
        val d = tr.sent.filterIsInstance<DetectMsg>().single()
        assertEquals(listOf("Kettle 91%", "Fincan 60%", "Emin değilim"), d.objects.map { it.label })
        assertEquals(listOf(false, false, true), d.objects.map { it.dashed })
        assertTrue(d.objects.none { it.label.contains("şişe") })
    }

    @Test fun failureShowsSafeSummary() {
        val (e, tr) = engine()
        val notices = mutableListOf<String>()
        e.onPhoneNotice = { notices += it }
        assertNull(e.onLensResponse(null))
        assertNull(e.onLensResponse("bozuk"))
        assertEquals(listOf("Görü alınamadı", "Görü alınamadı"), notices)
        assertTrue(tr.sent.filterIsInstance<CardMsg>().all { it.title == "Görü alınamadı" })
        assertTrue(tr.sent.none { it is DetectMsg })
    }
}

/**
 * Kaynak koruması (SPEC 6.6/6.11-1): telefon uygulamasında kareyi diske yazabilecek API'ler kullanılmaz.
 * Cihazda dizin taraması `app/src/androidTest` altındaki `NoImageFilesTest` ile yapılır.
 */
class NoDiskWriteSourceTest {
    private val forbidden = listOf(
        "FileOutputStream", "openFileOutput", "OutputFileOptions", "createTempFile",
        "MediaStore.Images.Media.insert", "cacheDir", "filesDir", "externalCacheDir", "getExternalFilesDir",
    )

    /** Tek istisna: anonim pilot özeti (yalnızca sayılar, SPEC Sprint 8-1). Bu dosya görüntü/ses türü taşıyamaz. */
    private val pilotExport = "PilotExport.kt"
    private val mediaTypes = listOf("Bitmap", "ByteArray", "jpeg", "Jpeg", "JPEG", "wav", "Wav", "audio", "Audio", "Image", "frame", "Frame")

    @Test fun pilotExportOnlyWritesText() {
        val f = File("../app/src/main/java/glass/app/$pilotExport")
        assertTrue(f.isFile, "pilot dışa aktarma dosyası bulunamadı")
        val hits = f.readLines().mapIndexedNotNull { i, line -> mediaTypes.firstOrNull { line.contains(it) }?.let { "${i + 1}: $it" } }
        assertTrue(hits.isEmpty(), "Pilot dosyasında görüntü/ses türü: $hits")
    }

    @Test fun appSourceHasNoFrameDiskWrites() {
        val src = File("../app/src/main")
        assertTrue(src.isDirectory, "app kaynağı bulunamadı: ${src.absolutePath}")
        val hits = src.walkTopDown().filter { it.isFile && it.extension == "kt" && it.name != pilotExport }.flatMap { f ->
            f.readLines().mapIndexedNotNull { i, line ->
                forbidden.firstOrNull { line.contains(it) }?.let { "${f.name}:${i + 1}: $it" }
            }
        }.toList()
        assertTrue(hits.isEmpty(), "Diske yazma riski: $hits")
    }
}

class WerTest {
    @Test fun basics() {
        assertEquals(0.0, Wer.compute("Anahtarım nerede?", "anahtarım nerede"))
        assertEquals(0.25, Wer.compute("bir iki üç dört", "bir iki dört"))
        assertEquals(1.0, Wer.compute("bir iki", "bir iki üç dört"))
        assertEquals("istanbul'a ığdır", Wer.normalize("İSTANBUL'a, IĞDIR!"))
    }

    @Test fun sentencesMatchSharedFile() {
        val file = File("../../shared/wer_sentences_tr.txt").readLines(Charsets.UTF_8)
            .map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
        assertEquals(file, Wer.SENTENCES)
    }
}

class BenchTest {
    private class Echo(override val id: String, override val available: Boolean = true) : AiProvider {
        override fun ask(question: String, context: AskContext) = ProviderAnswer("Cevap: ${question.take(10)}", id)
    }

    @Test fun runsEveryQuestionPerAvailableProvider() {
        var t = 0L
        val rows = ProviderBench.run(listOf(Echo("a"), Echo("b", available = false), Echo("c")), clock = { t += 5; t })
        assertEquals(20, ProviderBench.QUESTIONS.size)
        assertEquals(40, rows.size)
        assertEquals(setOf("a", "c"), rows.map { it.providerId }.toSet())
        assertTrue(rows.all { it.ms == 5L && it.error == null && it.lines.isNotEmpty() })
    }
}

class SensorFusionTest {
    private fun s(r: SensorReadings) = SensorFusion { r }.snapshot()

    @Test fun vehicleSignalsCombine() {
        assertEquals(true, s(SensorReadings(bluetoothCar = true, activityInVehicle = false)).inVehicle)
        assertEquals(true, s(SensorReadings(activityInVehicle = true)).inVehicle)
        assertEquals(false, s(SensorReadings(bluetoothCar = false)).inVehicle)
        assertEquals(null, s(SensorReadings()).inVehicle)
    }

    @Test fun manualOverridesWin() {
        assertEquals(false, s(SensorReadings(bluetoothCar = true, manualInVehicle = false)).inVehicle)
        assertEquals(true, s(SensorReadings(calendarMeeting = false, manualMeeting = true)).inMeeting)
        assertEquals(true, s(SensorReadings(calendarMeeting = true)).inMeeting)
    }

    @Test fun unknownSensorsGiveStricterLevels() {
        assertEquals(DrivingLevel.L3, DrivingPolicy.level(s(SensorReadings())))
        assertEquals(DrivingLevel.L3, DrivingPolicy.level(s(SensorReadings(bluetoothCar = true))))
        assertEquals(DrivingLevel.L2, DrivingPolicy.level(s(SensorReadings(bluetoothCar = true, locationSpeedKmh = 12.0))))
        assertEquals(DrivingLevel.L1, DrivingPolicy.level(s(SensorReadings(activityInVehicle = false))))
        assertEquals(DrivingLevel.L0, DrivingPolicy.level(s(SensorReadings(activityInVehicle = false, locationSpeedKmh = 3.0))))
    }

    @Test fun manualNotInVehicleWithoutLocationIsWalkingSafe() {
        // Konum izni yok, kullanıcı "araçta değilim" dedi: hız bilinmiyor ama elle mod -> L0
        assertEquals(DrivingLevel.L0, DrivingPolicy.level(s(SensorReadings(manualInVehicle = false, locationAvailable = false))))
    }

    @Test fun engineUsesProvider() {
        val tr = FakeTransport()
        var r = SensorReadings(bluetoothCar = true, locationSpeedKmh = 50.0)
        val e = GlassEngine(tr, {}, clock = { 0L }, zone = java.time.ZoneOffset.UTC)
        e.updateFrom(SensorFusion { r })
        assertEquals(DrivingLevel.L3, e.driving)
        assertTrue(tr.sent.contains(DrivingMsg(DrivingLevel.L3)))
    }
}
