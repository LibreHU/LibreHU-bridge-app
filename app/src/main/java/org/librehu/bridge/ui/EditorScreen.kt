package org.librehu.bridge.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.librehu.bridge.R
import org.librehu.bridge.data.BridgeClient
import org.librehu.bridge.data.Notices
import org.librehu.bridge.data.Remote
import org.librehu.bridge.data.Remote.objects
import org.librehu.bridge.data.Remote.str
import org.librehu.bridge.data.attempt

private val SPACES = listOf("system", "secure", "global").map { Option(it, it) }

/** Every key of Android's settings on the head unit (system, secure, global), as root: search, change, add, delete. */
@Composable
fun EditorScreen(link: UnitLink) {
    val client = BridgeClient.get(LocalContext.current)
    val scope = rememberCoroutineScope()
    var ns by rememberSaveable { mutableStateOf("system") }
    var rows by remember(ns) { mutableStateOf<List<Pair<String, String>>?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    // Key being changed, "" for a new one.
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    val loading = rememberLoading(link.connected, ns) { rows = Remote.simple(client, "settings.list", "ns" to ns).objects().map { it.str("key") to it.str("value") } }

    fun change(
        method: String,
        vararg params: Pair<String, String>,
    ) {
        scope.launch {
            attempt { Remote.simple(client, method, "ns" to ns, *params) }.onFailure(Notices::failed)
            loading.retry()
        }
    }
    val q = query.trim()
    val shown = rows.orEmpty().filter { q.isEmpty() || it.first.contains(q, true) || it.second.contains(q, true) }
    PageList {
        item(key = "top") {
            Column(Modifier.padding(bottom = 8.dp), Arrangement.spacedBy(8.dp)) {
                StatusCard(stringResource(R.string.editor_warning), Tone.WARNING)
                Choice(SPACES, ns, stringResource(R.string.tools_android_editor)) { ns = it }
                SearchField(query, stringResource(R.string.editor_search)) { query = it }
                ActionButton(stringResource(R.string.editor_add), { editing = "" }, icon = Icons.Default.Add, enabled = rows != null && link.connected)
            }
        }
        loadingState(loading, rows == null, R.string.reading)
        if (rows != null && shown.isEmpty()) item(key = "none") { Nothing(stringResource(R.string.settings_nothing, q)) }
        items(shown.size, key = { "k/${shown[it].first}" }) { i ->
            val (k, v) = shown[i]
            Line(k, i, shown.size, text = v.ifEmpty { "—" }, mono = true, maxLines = 2) { editing = k }
        }
    }
    editing?.let { old ->
        KeyDialog(old, rows.orEmpty().firstOrNull { it.first == old }?.second.orEmpty(), { editing = null }, { deleting = old }) { k, v ->
            editing = null
            change("settings.put", "key" to k, "value" to v)
        }
    }
    deleting?.let { k ->
        ConfirmDialog(stringResource(R.string.files_delete_title, k), stringResource(R.string.editor_warning), stringResource(R.string.files_delete), { deleting = null }, danger = true) {
            deleting = null
            editing = null
            change("settings.delete", "key" to k)
        }
    }
}

@Composable
private fun KeyDialog(
    old: String,
    initial: String,
    onDismiss: () -> Unit,
    onDelete: () -> Unit,
    onSave: (String, String) -> Unit,
) {
    var key by rememberSaveable(old) { mutableStateOf(old) }
    var value by rememberSaveable(old) { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(old.ifEmpty { stringResource(R.string.editor_add) }) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (old.isEmpty()) OutlinedTextField(key, { key = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.editor_key)) })
                OutlinedTextField(value, { value = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.editor_value)) })
            }
        },
        confirmButton = { ActionButton(stringResource(R.string.editor_save), { onSave(key.trim(), value) }, emphasis = Emphasis.FILLED, enabled = key.isNotBlank()) },
        dismissButton = {
            if (old.isNotEmpty()) ActionButton(stringResource(R.string.files_delete), onDelete, emphasis = Emphasis.TEXT, danger = true)
            ActionButton(stringResource(android.R.string.cancel), onDismiss, emphasis = Emphasis.TEXT)
        },
    )
}
