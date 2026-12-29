package org.librehu.bridge.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Article
import androidx.compose.material.icons.filled.DeveloperBoard
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.SettingsBackupRestore
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import org.librehu.bridge.R
import org.librehu.bridge.data.BridgeClient
import org.librehu.bridge.data.InternetShare
import org.librehu.bridge.data.Notices
import org.librehu.bridge.data.Remote
import org.librehu.bridge.data.Transfers
import org.librehu.bridge.data.attempt

/** A way to restart the head unit: `reboot`'s mode, its name, what it does. */
private enum class Restart(
    val mode: String,
    val label: Int,
    val hint: Int,
    val icon: ImageVector,
) {
    NORMAL("normal", R.string.tools_reboot, R.string.tools_reboot_hint, Icons.Default.RestartAlt),
    RECOVERY("recovery", R.string.tools_recovery, R.string.tools_reboot_hint, Icons.Default.SettingsBackupRestore),
    FASTBOOT("bootloader", R.string.tools_fastboot, R.string.tools_fastboot_hint, Icons.Default.DeveloperBoard),
}

private val LOGS = listOf("librehu" to R.string.logs_librehu, "logcat" to R.string.logs_logcat, "kernel" to R.string.logs_kernel)

/**
 * Tools of the head unit: restart (Android, recovery, fastboot, each confirmed), logs saved on the phone (LibreHU's
 * lines, logcat, kernel), the advanced editor of Android's settings, and what this head unit is. What needs root on the
 * head unit is greyed without it, and says so.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ToolsTab(
    link: UnitLink,
    openEditor: () -> Unit,
) {
    val context = LocalContext.current
    val client = BridgeClient.get(context)
    val scope = rememberCoroutineScope()
    val transfers = remember { Transfers.get(context) }
    val transfer by transfers.current.collectAsStateWithLifecycle()
    val writing by transfers.writing.collectAsStateWithLifecycle()
    val share = remember { InternetShare.get(context) }
    val internet by share.on.collectAsStateWithLifecycle()
    val log by transfers.log.collectAsStateWithLifecycle()
    var restart by rememberSaveable { mutableStateOf<Restart?>(null) }
    val info = link.info
    val root = info?.root == true && link.connected
    var asking by rememberSaveable { mutableStateOf(false) }
    val save =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
            val path = log
            asking = false
            transfers.logTaken()
            if (uri != null && path != null) transfers.download(path, uri, R.string.logs_saved)
        }
    LaunchedEffect(log) {
        val path = log
        if (path != null && !asking) {
            asking = true
            save.launch(path.substringAfterLast('/'))
        }
    }
    val about = about(link)
    PageList {
        if (info != null && !info.root) item(key = "root") { StatusCard(stringResource(R.string.tools_no_root), Tone.INFO) }
        if (info?.has("reboot") != false) {
            item(key = "restart") { SectionTitle(stringResource(R.string.tools_restart)) }
            items(Restart.entries.size, key = { "r/$it" }) { i ->
                val r = Restart.entries[i]
                Line(stringResource(r.label), i, Restart.entries.size, icon = r.icon, enabled = root) { restart = r }
            }
        }
        if (info?.has("logs") == true) {
            item(key = "logs") { SectionTitle(stringResource(R.string.tools_logs)) }
            items(LOGS.size, key = { "l/$it" }) { i ->
                val (kind, name) = LOGS[i]
                Line(
                    stringResource(name),
                    i,
                    LOGS.size,
                    icon = Icons.AutoMirrored.Filled.Article,
                    enabled = root && writing == null && transfer == null,
                    trailing = if (writing == kind) ({ LoadingIndicator(Modifier.size(40.dp)) }) else null,
                ) { transfers.writeLog(kind) }
            }
            item(key = "logs/hint") { LongText(stringResource(R.string.tools_logs_hint), Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
        }
        if (info?.has("settings") == true) {
            item(key = "android") { SectionTitle(stringResource(R.string.tools_android)) }
            item(key = "editor") {
                Line(stringResource(R.string.tools_android_editor), 0, 1, text = stringResource(R.string.tools_android_editor_hint), icon = Icons.Default.Memory, enabled = root, trailing = { Arrow() }, onClick = openEditor)
            }
        }
        if (info?.has("relay") == true) {
            item(key = "internet") { SectionTitle(stringResource(R.string.internet_section)) }
            item(key = "internet/on") { SwitchLine(stringResource(R.string.internet_on), internet, 0, 1, stringResource(R.string.internet_hint)) { share.set(it) } }
        }
        item(key = "about") { SectionTitle(stringResource(R.string.tools_about)) }
        items(about.size, key = { "a/$it" }) { i -> Line(about[i].first, i, about.size, text = about[i].second) }
        if (info != null && info.bridge < 2) item(key = "old") { StatusCard(stringResource(R.string.update_service), Tone.INFO, Modifier.padding(top = 12.dp)) }
    }
    restart?.let { r ->
        ConfirmDialog(stringResource(r.label), stringResource(r.hint), stringResource(R.string.tools_confirm), { restart = null }) {
            restart = null
            scope.launch {
                attempt { Remote.simple(client, "reboot", "mode" to r.mode) }
                    .onSuccess { say(context, R.string.tools_rebooting) }
                    .onFailure(Notices::failed)
            }
        }
    }
}

@Composable
private fun about(link: UnitLink): List<Pair<String, String>> {
    val info = link.info
    val yes = stringResource(R.string.yes)
    val no = stringResource(R.string.no)
    return listOfNotNull(
        stringResource(R.string.about_unit) to link.unit.name,
        stringResource(R.string.about_fp) to link.unit.fingerprint.chunked(4).take(8).joinToString(" "),
        info?.let { stringResource(R.string.about_api) to "${it.api} · bridge ${it.bridge}" },
        info?.let { stringResource(R.string.about_root) to if (it.root) yes else no },
        info?.let { stringResource(R.string.about_root_files) to if (it.rootFiles) yes else no },
    )
}
