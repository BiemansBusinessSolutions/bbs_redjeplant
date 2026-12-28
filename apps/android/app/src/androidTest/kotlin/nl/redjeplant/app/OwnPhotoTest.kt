package nl.redjeplant.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** A chosen photo is made smaller, and gets a white ground because a JPEG has no transparency. */
@RunWith(AndroidJUnit4::class)
class OwnPhotoTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as RedJePlantApp

    @Test
    fun keepsASmallerPhoto() {
        val shot = File(app.cacheDir, "own-photo-test.png")
        val large = Bitmap.createBitmap(1500, 2000, Bitmap.Config.ARGB_8888)
        shot.outputStream().use { large.compress(Bitmap.CompressFormat.PNG, 100, it) }
        try {
            val picture = runBlocking {
                assertTrue(app.ownPhoto.copy(Uri.fromFile(shot)))
                app.ownPhoto.picture()
            }
            assertEquals(768 to 1024, picture.width to picture.height)
            val stored = BitmapFactory.decodeByteArray(picture.jpeg, 0, picture.jpeg.size)
            assertEquals(768 to 1024, stored.width to stored.height)
            assertEquals(Color.WHITE, stored.getPixel(300, 300))
        } finally {
            shot.delete()
            app.ownPhoto.delete()
        }
    }
}
