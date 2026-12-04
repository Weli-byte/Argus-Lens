package glass.app

import android.content.Context
import android.util.Size
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner

/**
 * CameraX ile tek kare. Bellek içi yakalama (`OnImageCapturedCallback`) kullanılır;
 * dosyaya kaydeden yakalama yolu bilerek yoktur.
 */
class CameraCapture(private val context: Context) {
    private var imageCapture: ImageCapture? = null

    fun bind(owner: LifecycleOwner, onReady: (Boolean) -> Unit) {
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            try {
                val provider = future.get()
                val capture = ImageCapture.Builder()
                    .setResolutionSelector(
                        ResolutionSelector.Builder()
                            .setResolutionStrategy(
                                ResolutionStrategy(Size(1280, 720), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER)
                            ).build()
                    )
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .build()
                provider.unbindAll()
                provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, capture)
                imageCapture = capture
                onReady(true)
            } catch (e: Exception) {
                onReady(false)
            }
        }, ContextCompat.getMainExecutor(context))
    }

    /** Sonuç: en fazla 720p JPEG baytları ya da null. */
    fun takeJpeg(onResult: (ByteArray?) -> Unit) {
        val capture = imageCapture ?: return onResult(null)
        capture.takePicture(ContextCompat.getMainExecutor(context), object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image: ImageProxy) {
                val bytes = try {
                    val buf = image.planes[0].buffer
                    val raw = ByteArray(buf.remaining()).also { buf.get(it) }
                    FrameCodec.toJpeg720(raw, image.imageInfo.rotationDegrees)
                } catch (e: Exception) {
                    null
                } finally {
                    image.close()
                }
                onResult(bytes)
            }

            override fun onError(exception: ImageCaptureException) = onResult(null)
        })
    }
}
