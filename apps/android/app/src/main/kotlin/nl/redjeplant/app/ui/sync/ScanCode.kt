package nl.redjeplant.app.ui.sync

import android.util.Size
import androidx.camera.compose.CameraXViewfinder
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceRequest
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.camera.viewfinder.core.ImplementationMode
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.withContext
import nl.redjeplant.app.R
import nl.redjeplant.app.ui.common.LineButton
import nl.redjeplant.app.ui.common.withCamera
import java.nio.ByteBuffer
import java.util.concurrent.Executors

/** Scans a QR code with the camera, live. [onScanned] says whether it is one that can be used here; until then it goes on looking. */
@Composable
fun ScanCode(onScanned: (String) -> Boolean) {
    var open by remember { mutableStateOf(false) }
    LineButton(stringResource(R.string.sync_scan), withCamera { open = true })
    if (open) Scanner(onScanned) { open = false }
}

@Composable
private fun Scanner(onScanned: (String) -> Boolean, onClose: () -> Unit) {
    var failed by remember { mutableStateOf(false) }
    var other by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.sync_scan)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
                if (!failed) {
                    Text(stringResource(R.string.sync_scan_aim))
                    Box(Modifier.testTag("camera").fillMaxWidth().aspectRatio(1f).clip(MaterialTheme.shapes.medium).background(Color.Black)) {
                        Camera(onFailed = { failed = true }) { text ->
                            if (done) return@Camera
                            if (onScanned(text)) {
                                done = true
                                onClose()
                            } else other = true
                        }
                    }
                }
                if (failed || other) {
                    Text(stringResource(if (failed) R.string.sync_scan_failed else R.string.sync_scan_other), Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                }
            }
        },
        confirmButton = { TextButton(onClose) { Text(stringResource(R.string.sync_cancel)) } },
    )
}

/** The picture of the camera; [onText] gets every QR code that is in it. Nothing is kept. */
@Composable
private fun Camera(onFailed: () -> Unit, onText: (String) -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val text by rememberUpdatedState(onText)
    val failed by rememberUpdatedState(onFailed)
    var surface by remember { mutableStateOf<SurfaceRequest?>(null) }
    LaunchedEffect(context, owner) {
        val worker = Executors.newSingleThreadExecutor()
        val preview = Preview.Builder().build().apply { setSurfaceProvider { surface = it } }
        val size = ResolutionStrategy(Size(1280, 720), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)
        val analysis = ImageAnalysis.Builder().setResolutionSelector(ResolutionSelector.Builder().setResolutionStrategy(size).build()).build()
        analysis.setAnalyzer(worker) { image ->
            image.use(::readQr)?.let { found -> context.mainExecutor.execute { text(found) } }
        }
        var provider: ProcessCameraProvider? = null
        // CameraX wants the main thread, also to stop.
        withContext(Dispatchers.Main) {
            try {
                provider = ProcessCameraProvider.awaitInstance(context)
                val back = CameraSelector.DEFAULT_BACK_CAMERA
                provider.bindToLifecycle(owner, if (provider.hasCamera(back)) back else CameraSelector.DEFAULT_FRONT_CAMERA, preview, analysis)
                awaitCancellation()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // No camera, or another app holds on to it.
                failed()
            } finally {
                provider?.unbind(preview, analysis)
                analysis.clearAnalyzer()
                worker.shutdown()
            }
        }
    }
    // Embedded: a surface of its own would not follow the corners of the box, or stay inside the window.
    surface?.let { CameraXViewfinder(it, Modifier.fillMaxSize(), implementationMode = ImplementationMode.EMBEDDED) }
}

private fun readQr(image: ImageProxy): String? = image.planes[0].let { readQr(it.buffer, it.rowStride, image.width, image.height) }

/** What the QR code says in the square in the middle of a picture, of which [light] is how light every pixel is. How it is turned does not matter. */
internal fun readQr(light: ByteBuffer, rowStride: Int, width: Int, height: Int): String? {
    // The last row may stop before its stride does.
    val bytes = ByteArray(maxOf(light.remaining(), rowStride * height)).also { light.get(it, 0, light.remaining()) }
    val side = minOf(width, height)
    val source = PlanarYUVLuminanceSource(bytes, rowStride, height, (width - side) / 2, (height - side) / 2, side, side, false)
    return try {
        QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source)), mapOf(DecodeHintType.TRY_HARDER to true)).text
    } catch (_: ReaderException) {
        null
    }
}
