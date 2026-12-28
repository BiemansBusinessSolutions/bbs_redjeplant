package nl.redjeplant.app.ui.common

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import nl.redjeplant.app.R

/** What a button does that runs [use] once the app may use the camera. It asks the first time, and says where to change a no. */
@Composable
fun withCamera(use: () -> Unit): () -> Unit {
    val context = LocalContext.current
    var refused by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) use() else refused = true }
    if (refused) AlertDialog(
        onDismissRequest = { refused = false },
        text = { Text(stringResource(R.string.camera_off)) },
        confirmButton = {
            TextButton({
                refused = false
                context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
            }) { Text(stringResource(R.string.camera_off_settings)) }
        },
        dismissButton = { TextButton({ refused = false }) { Text(stringResource(R.string.sync_cancel)) } },
    )
    return {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) use()
        else ask.launch(Manifest.permission.CAMERA)
    }
}
