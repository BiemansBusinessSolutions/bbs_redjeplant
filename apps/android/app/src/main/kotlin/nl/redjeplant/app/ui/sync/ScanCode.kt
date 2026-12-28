package nl.redjeplant.app.ui.sync

import android.content.ActivityNotFoundException
import android.graphics.Bitmap
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.graphics.scale
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nl.redjeplant.app.R
import nl.redjeplant.app.data.PlantPhoto
import nl.redjeplant.app.ui.common.LineButton

/** Takes a photo of a QR code with the phone's camera app, which needs no permission. [onScanned] gets null when there is no code on it. */
@Composable
fun ScanCode(photo: PlantPhoto, onScanned: (String?) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
        if (taken && photo.accept()) scope.launch {
            busy = true
            val text = runCatching { photo.read(SIDES.max()) }.getOrNull()?.let { withContext(Dispatchers.Default) { readQr(it) } }
            photo.delete()
            busy = false
            onScanned(text)
        }
    }
    LineButton(stringResource(if (busy) R.string.sync_looking else R.string.sync_scan), {
        try {
            if (!busy) camera.launch(photo.forCamera())
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, R.string.identify_no_camera, Toast.LENGTH_LONG).show()
        }
    })
}

/** The short side in pixels: a code is found best when its squares are neither tiny nor full of noise. */
private val SIDES = listOf(600, 1200, 2000)

/** What the QR code on a photo says, or null. */
internal fun readQr(photo: Bitmap): String? = SIDES.firstNotNullOfOrNull { side ->
    val factor = side.toDouble() / minOf(photo.width, photo.height)
    val image = if (factor < 1) photo.scale((photo.width * factor).toInt(), (photo.height * factor).toInt()) else photo
    val pixels = IntArray(image.width * image.height).also { image.getPixels(it, 0, image.width, 0, 0, image.width, image.height) }
    try {
        QRCodeReader().decode(BinaryBitmap(HybridBinarizer(RGBLuminanceSource(image.width, image.height, pixels))), mapOf(DecodeHintType.TRY_HARDER to true)).text
    } catch (_: ReaderException) {
        null
    }
}
