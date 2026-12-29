package nl.redjeplant.app.ui.identify

import android.content.ActivityNotFoundException
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import nl.redjeplant.app.R
import nl.redjeplant.app.data.PlantPhoto
import nl.redjeplant.app.ui.common.IconAction
import nl.redjeplant.app.ui.common.withCamera

/** Take a photo with the phone's camera app, or choose one. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PhotoButtons(photo: PlantPhoto, onPhoto: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    fun say(text: Int) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()

    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken -> if (taken && photo.accept()) onPhoto() }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch { if (photo.copy(uri)) onPhoto() else say(R.string.identify_error) }
    }
    val take = withCamera {
        try {
            camera.launch(photo.forCamera())
        } catch (_: ActivityNotFoundException) {
            say(R.string.identify_no_camera)
        }
    }
    FlowRow(modifier, Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
        IconAction(R.drawable.action_camera, stringResource(R.string.identify_take), take)
        IconAction(R.drawable.action_photo, stringResource(R.string.identify_choose), {
            gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        })
    }
}
