package org.librehu.bridge.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.librehu.bridge.BuildConfig
import org.librehu.bridge.R
import org.librehu.bridge.data.AppUpdate
import org.librehu.bridge.data.AutoVisibility
import org.librehu.bridge.data.attempt

/*
 * Infos: this app's version and its updates, the Appropriate Legal Notices (GNU AGPL v3 section 5 d) and the notices of
 * the other projects it uses. Copyright, licence (AGPL-3.0-or-later with the additional terms of its section 7: keep
 * "Based on LibreHU", mark a modified version as such), source code (section 13), contact, and the licence texts
 * (res/raw/licence_*.txt).
 */

/** A project whose code, resources or data the app uses: author, licence, and the licence text to show. */
internal class InfoNotice(
    val name: String,
    val author: String,
    val licence: String,
    val text: Int,
)

/** Source code of the app, offered to every user (AGPL section 13). */
private const val INFO_SOURCE = "https://github.com/LibreHU/LibreHU-bridge-app"

internal val INFO_NOTICES =
    listOf(
        InfoNotice("Jetpack Compose, AndroidX, Material 3", "Google, The Android Open Source Project", "Apache-2.0", R.raw.licence_apache),
        InfoNotice("Kotlin, kotlinx.coroutines", "JetBrains", "Apache-2.0", R.raw.licence_apache),
        InfoNotice("kotlinx.serialization", "JetBrains", "Apache-2.0", R.raw.licence_apache),
        InfoNotice("Car App Library", "Google", "Apache-2.0", R.raw.licence_apache),
        InfoNotice("zxing-android-embedded, ZXing", "JourneyApps, ZXing authors", "Apache-2.0", R.raw.licence_apache),
        InfoNotice("Google Sans Flex", "Google", "SIL OFL 1.1", R.raw.licence_ofl_google_sans_flex),
    )

@Composable
internal fun InfoScreen() {
    // Title and text of the licence being read.
    var shown by rememberSaveable { mutableStateOf<Pair<String, Int>?>(null) }
    val agpl = stringResource(R.string.info_licence_text)
    val terms = stringResource(R.string.info_terms)
    PageList {
        item(key = "update") { UpdatePanel() }
        item(key = "librehu") { SectionTitle(stringResource(R.string.info_based_on)) }
        item(key = "legal") {
            Panel {
                Text(stringResource(R.string.info_copyright), style = MaterialTheme.typography.bodyMedium)
                LongText(stringResource(R.string.info_licence))
                SelectionContainer { Text(stringResource(R.string.info_source, INFO_SOURCE), style = MaterialTheme.typography.bodyMedium) }
                SelectionContainer { Text(stringResource(R.string.info_contact), style = MaterialTheme.typography.bodyMedium) }
            }
        }
        item(key = "agpl") { Line(agpl, 0, 2, Modifier.padding(top = 8.dp), trailing = { Arrow() }) { shown = agpl to R.raw.licence_agpl } }
        item(key = "terms") { Line(terms, 1, 2, trailing = { Arrow() }) { shown = terms to R.raw.licence_terms } }
        item(key = "others") { SectionTitle(stringResource(R.string.info_others)) }
        items(INFO_NOTICES.size, key = { "n/$it" }) { i ->
            val n = INFO_NOTICES[i]
            Line(n.name, i, INFO_NOTICES.size, text = "${n.author} · ${n.licence}", trailing = { Arrow() }) { shown = n.name to n.text }
        }
    }
    shown?.let { (title, res) -> LicenceDialog(title, res) { shown = null } }
}

/** This app's version, and a look at GitHub for a newer one (the CI's release of this edition), to download it. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun UpdatePanel() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Result<AppUpdate.Release>?>(null) }
    val type = MaterialTheme.typography
    Panel {
        Text(stringResource(R.string.update_title), style = type.titleMediumEmphasized)
        Text(stringResource(R.string.update_installed, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE), style = type.bodyLarge)
        val release = result?.getOrNull()
        when {
            checking -> LoadingIndicator()
            result?.isFailure == true -> StatusCard(stringResource(R.string.update_offline), Tone.ERROR)
            release?.newer == true -> {
                StatusCard(stringResource(R.string.update_available, release.versionName, release.versionCode), Tone.INFO)
                if (release.sha256.isNotEmpty()) {
                    Text(stringResource(R.string.update_sha), style = type.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    SelectionContainer { Text(release.sha256, style = type.bodySmall, fontFamily = FontFamily.Monospace) }
                }
            }
            release != null -> StatusCard(stringResource(R.string.update_none), Tone.INFO)
        }
        if (release?.newer == true) {
            ActionButton(stringResource(R.string.update_download), { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(release.apkUrl))) } }, icon = Icons.Default.Download, emphasis = Emphasis.FILLED)
        } else {
            ActionButton(stringResource(R.string.update_check), {
                checking = true
                scope.launch {
                    result = attempt { withContext(Dispatchers.IO) { AppUpdate.latest() } }
                    checking = false
                }
            }, icon = Icons.Default.Refresh, enabled = !checking)
        }
    }
}

/** Whether Android Auto lists this app, and the two ways to get there ([AutoVisibility]). */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun AutoScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var installer by remember { mutableStateOf(AutoVisibility.installer(context)) }
    var working by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val visible = installer == AutoVisibility.PLAY
    PageList {
        item(key = "state") {
            Panel {
                Text(stringResource(if (visible) R.string.aa_on else R.string.aa_off), style = MaterialTheme.typography.titleMediumEmphasized)
                LongText(if (visible) stringResource(R.string.aa_ok) else stringResource(R.string.aa_hidden, installer ?: stringResource(R.string.aa_no_installer)))
            }
        }
        if (visible) return@PageList
        item(key = "root/title") { SectionTitle(stringResource(R.string.aa_with_root)) }
        item(key = "root") {
            Panel {
                Text(stringResource(R.string.aa_root_hint), style = MaterialTheme.typography.bodyMedium)
                if (failed) StatusCard(stringResource(R.string.aa_root_failed), Tone.ERROR, onClose = { failed = false })
                if (working) {
                    LoadingIndicator()
                } else {
                    ActionButton(stringResource(R.string.aa_fix_root), {
                        working = true
                        scope.launch {
                            failed = withContext(Dispatchers.IO) { AutoVisibility.reinstallAsPlay(context) }.isFailure
                            working = false
                            installer = AutoVisibility.installer(context)
                        }
                    }, emphasis = Emphasis.FILLED)
                }
            }
        }
        item(key = "adb/title") { SectionTitle(stringResource(R.string.aa_without_root)) }
        item(key = "adb") {
            Panel {
                Text(stringResource(R.string.aa_adb), style = MaterialTheme.typography.bodyMedium)
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    SelectionContainer(Modifier.weight(1f)) { Text(AutoVisibility.ADB_COMMAND, style = MaterialTheme.typography.bodyMedium, fontFamily = FontFamily.Monospace) }
                    IconKey(Icons.Default.ContentCopy, stringResource(R.string.copy), { copy(context, AutoVisibility.ADB_COMMAND) }, emphasis = Emphasis.TONAL)
                }
                LongText(stringResource(R.string.aa_then))
            }
        }
    }
}

private fun copy(
    context: Context,
    text: String,
) {
    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("adb", text))
    // Android 13 and later shows what was copied by itself.
    if (Build.VERSION.SDK_INT < 33) say(context, R.string.copied)
}

@Composable
private fun LicenceDialog(
    title: String,
    res: Int,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val paragraphs =
        remember(res) {
            runCatching { context.resources.openRawResource(res).bufferedReader().use { it.readText() } }
                .getOrDefault("")
                .split("\n\n")
                .map { it.trim('\n') }
                .filter { it.isNotBlank() }
        }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            LazyColumn(Modifier.heightIn(max = 560.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(paragraphs.size) { Text(paragraphs[it], style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = { ActionButton(stringResource(R.string.info_close), onDismiss, emphasis = Emphasis.TEXT) },
    )
}
