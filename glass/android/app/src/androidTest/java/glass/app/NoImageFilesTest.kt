package glass.app

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File

/** Cihazda: kare işleme yolundan sonra uygulama dizinlerinde görüntü dosyası olmamalı (SPEC 6.6). */
@RunWith(AndroidJUnit4::class)
class NoImageFilesTest {
    private val imageExt = setOf("jpg", "jpeg", "png", "webp", "bmp", "heic")

    private fun images(root: File?): List<File> =
        root?.walkTopDown()?.filter { it.isFile && it.extension.lowercase() in imageExt }?.toList() ?: emptyList()

    @Test fun frameProcessingLeavesNoImageFiles() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val bmp = Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.DKGRAY) }
        val src = ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
        val out = FrameCodec.toJpeg720(src, 90)
        assertTrue(out != null && out.isNotEmpty())
        val dirs = listOf(ctx.filesDir, ctx.cacheDir, ctx.externalCacheDir, ctx.getExternalFilesDir(null), ctx.dataDir)
        val found = dirs.flatMap { images(it) }
        assertTrue("Görüntü dosyası bulundu: $found", found.isEmpty())
    }
}
