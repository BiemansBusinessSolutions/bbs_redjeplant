package nl.redjeplant.app.ui.settings

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.content.res.AssetManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import nl.redjeplant.app.R
import nl.redjeplant.app.reminders.ReminderNotifications
import nl.redjeplant.app.sync.SyncStatus
import nl.redjeplant.app.ui.common.Gutter
import nl.redjeplant.app.ui.common.LineButton
import nl.redjeplant.app.ui.common.MainButton
import nl.redjeplant.app.ui.common.Page
import nl.redjeplant.app.ui.common.Section
import nl.redjeplant.app.ui.sync.noticeOf
import nl.redjeplant.app.ui.theme.Rjp
import nl.redjeplant.core.legal.LegalDetails
import java.time.LocalDate

private const val JSON = "application/json"
/** The postal address stands there, and not in the app. */
private const val COMPANY = "https://redjeplant.nl/settings"
private const val PRIVACY = "https://redjeplant.nl/privacy.html"

/** Backup, language and who makes the app. [again] is a press on the tab that is already open: back to the top. */
@Composable
fun SettingsScreen(model: SettingsViewModel, again: Flow<Unit>, onSync: () -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(JSON)) { uri -> uri?.let(model::save) }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(model::pick) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}

    // Restored reminders are of no use without notifications; ask as if they had just been switched on.
    LaunchedEffect(state.outcome) {
        if ((state.outcome as? BackupOutcome.Restored)?.reminders == true && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !ReminderNotifications.enabled(context)
        ) {
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    LifecycleResumeEffect(model) {
        model.look()
        onPauseOrDispose {}
    }
    val scroll = rememberScrollState()
    LaunchedEffect(again) { again.collectLatest { scroll.animateScrollTo(0) } }
    CompositionLocalProvider(LocalContentColor provides Rjp.colours.text) {
        SettingsContent(
            state,
            onSave = { create.launch("redjeplant-backup-${LocalDate.now()}.json") },
            // Many file apps do not know the type of a .json file, so any file can be picked; the content is checked.
            onPick = { open.launch(arrayOf("*/*")) },
            onRestore = model::restore,
            onCancel = model::cancelRestore,
            onSync = onSync,
            scroll = scroll,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsContent(
    state: SettingsState,
    onSave: () -> Unit,
    onPick: () -> Unit,
    onRestore: () -> Unit,
    onCancel: () -> Unit,
    onSync: () -> Unit,
    scroll: ScrollState = rememberScrollState(),
) {
    Column(
        Modifier.fillMaxSize().background(Rjp.colours.background).verticalScroll(scroll).statusBarsPadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(Modifier.widthIn(max = Page).fillMaxWidth().padding(horizontal = Gutter).padding(top = 24.dp, bottom = 40.dp)) {
            Text(stringResource(R.string.settings_title), Modifier.semantics { heading() }, style = MaterialTheme.typography.displaySmall)
            val syncs = state.sync.status == SyncStatus.ON
            if (syncs || state.syncOffered) Section(stringResource(R.string.sync_title)) {
                Text(stringResource(state.sync.attention?.let(::noticeOf) ?: if (syncs) R.string.sync_heading else R.string.sync_settings_off))
                LineButton(stringResource(if (syncs) R.string.sync_settings_manage else R.string.sync_settings_open), onSync, Modifier.padding(top = 8.dp))
            }
            Section(stringResource(R.string.backup_title)) {
                Text(stringResource(if (syncs) R.string.backup_body_sync else R.string.backup_body))
                FlowRow(Modifier.padding(top = 8.dp), Arrangement.spacedBy(10.dp), Arrangement.spacedBy(10.dp)) {
                    MainButton(stringResource(R.string.backup_save), onSave, enabled = !state.busy)
                    LineButton(stringResource(R.string.backup_restore), onPick, Modifier.heightIn(min = 60.dp))
                }
                state.outcome?.let { Text(outcomeText(it), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.titleMedium) }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Section(stringResource(R.string.settings_language)) { Language() }
            Section(stringResource(R.string.settings_about)) { About(state.legal, state.plantData) }
        }
    }
    state.pending?.let { pending ->
        AlertDialog(
            onDismissRequest = onCancel,
            text = { Text(stringResource(R.string.backup_confirm, pending.name)) },
            confirmButton = { TextButton(onRestore) { Text(stringResource(R.string.backup_confirm_yes)) } },
            dismissButton = { TextButton(onCancel) { Text(stringResource(R.string.plants_cancel)) } },
        )
    }
}

@Composable
private fun outcomeText(outcome: BackupOutcome): String = when (outcome) {
    BackupOutcome.Saved -> stringResource(R.string.backup_saved)
    is BackupOutcome.Restored -> with(outcome.result) {
        stringResource(R.string.backup_restored, inserted.toString(), updated.toString(), skipped.toString())
    }
    BackupOutcome.NotABackup -> stringResource(R.string.backup_not_a_backup)
    BackupOutcome.TooNew -> stringResource(R.string.backup_too_new)
    BackupOutcome.Failed -> stringResource(R.string.plants_action_failed)
}

/** Android keeps the language per app, from Android 13 on; before that the app follows the phone. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun Language() {
    val context = LocalContext.current
    LineButton(stringResource(R.string.settings_language_now), {
        try {
            context.startActivity(Intent(Settings.ACTION_APP_LOCALE_SETTINGS, Uri.fromParts("package", context.packageName, null)))
        } catch (_: ActivityNotFoundException) {
            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
        }
    })
}

@Composable
private fun About(legal: LegalDetails?, plantData: String?) {
    val context = LocalContext.current
    val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
    Text(stringResource(R.string.settings_about_body))
    if (legal != null) {
        Column(Modifier.padding(vertical = 8.dp)) {
            Text(stringResource(R.string.legal_made_by), color = Rjp.colours.muted, style = MaterialTheme.typography.bodyMedium)
            Text(legal.name, style = MaterialTheme.typography.titleMedium)
            legal.kvk?.let { Text("${stringResource(R.string.legal_kvk)} $it") }
            legal.vat?.let { Text("${stringResource(R.string.legal_vat)} $it") }
            legal.email?.let { email ->
                val mailto = legal.mailto
                if (mailto == null) Text(email) else Link(email) {
                    try {
                        context.startActivity(Intent(Intent.ACTION_SENDTO, mailto.toUri()))
                    } catch (_: ActivityNotFoundException) {
                        // No mail app on this phone; the address itself is on the screen.
                    }
                }
            }
        }
    }
    val links = LocalUriHandler.current
    Link(stringResource(R.string.legal_details)) { links.openUri(COMPANY) }
    Link(stringResource(R.string.settings_privacy)) { links.openUri(PRIVACY) }
    Text(stringResource(R.string.settings_version, version))
    if (plantData != null) Text(stringResource(R.string.settings_plant_data, plantData))
    Text(stringResource(R.string.legal_licence))
    Software()
}

/** What the app is built with, and under which licence file in assets/licences/. */
private val SOFTWARE = listOf(
    "Android Jetpack, Kotlin, Guava, JSpecify, ZXing, MobileNetV4 (timm)" to "apache-2.0.txt",
    "BioCLIP 2" to "bioclip-2-MIT.txt",
    "Bouncy Castle" to "bouncy-castle-MIT.txt",
    "ONNX Runtime" to "onnx-runtime-MIT.txt",
    "Rethink Sans" to "rethink-sans-OFL.txt",
)

/** The release of the identification model. It lists the maker and licence of every photo that the model learned from. */
private fun modelRelease(assets: AssetManager): String {
    val model = Json.parseToJsonElement(assets.open("identify/model.json").use { it.readBytes().decodeToString() }).jsonObject
    return "https://github.com/BiemansBusinessSolutions/bbs_redjeplant/releases/tag/" + model.getValue("release").jsonPrimitive.content
}

@Composable
private fun Software() {
    var open by rememberSaveable { mutableStateOf(false) }
    Link(stringResource(R.string.settings_software)) { open = !open }
    if (!open) return
    for ((name, file) in SOFTWARE) {
        var shown by rememberSaveable(file) { mutableStateOf(false) }
        Link(name) { shown = !shown }
        if (shown) Licence(file)
    }
    Text("SQLite", Modifier.padding(vertical = 12.dp))
    val links = LocalUriHandler.current
    val assets = LocalContext.current.assets
    Link(stringResource(R.string.settings_training_photos)) { links.openUri(modelRelease(assets)) }
}

@Composable
private fun Licence(file: String) {
    val assets = LocalContext.current.assets
    val text by produceState("", file) {
        value = withContext(Dispatchers.IO) { assets.open("licences/$file").use { it.readBytes().decodeToString() } }
    }
    Text(text, style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun Link(text: String, onClick: () -> Unit) {
    Text(text, Modifier.clickable(onClick = onClick).heightIn(min = 48.dp).padding(vertical = 12.dp), textDecoration = TextDecoration.Underline)
}
