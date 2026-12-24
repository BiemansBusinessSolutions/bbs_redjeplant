package nl.redjeplant.app.ui.sync

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import androidx.compose.material3.MaterialTheme
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter

/** Always dark on white: not every camera reads the reverse. */
@Composable
fun QrCode(text: String, description: String, modifier: Modifier = Modifier) {
    val bitmap = remember(text) { qrBitmap(text).asImageBitmap() }
    Image(
        bitmap, description, modifier.widthIn(max = 280.dp).fillMaxWidth().aspectRatio(1f).clip(MaterialTheme.shapes.medium),
        filterQuality = FilterQuality.None,
    )
}

/** One pixel per square. */
internal fun qrBitmap(text: String): Bitmap {
    val squares = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 3))
    val pixels = IntArray(squares.width * squares.height) { i ->
        if (squares[i % squares.width, i / squares.width]) 0xFF2B1230.toInt() else 0xFFFFFFFF.toInt()
    }
    return Bitmap.createBitmap(pixels, squares.width, squares.height, Bitmap.Config.ARGB_8888)
}
