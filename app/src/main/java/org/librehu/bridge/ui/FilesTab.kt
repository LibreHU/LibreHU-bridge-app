package org.librehu.bridge.ui

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import org.librehu.bridge.R
import org.librehu.bridge.data.BridgeClient
import org.librehu.bridge.data.Notices
import org.librehu.bridge.data.Remote
import org.librehu.bridge.data.RemoteFile
import org.librehu.bridge.data.Transfers
import org.librehu.bridge.data.attempt
import java.text.DateFormat
import java.util.Date

/** A phone file chosen to be sent, whose name is already taken in the folder. */
private class Clash(
    val uri: Uri,
    val name: String,
    val size: Long,
)

/**
 * The head unit's files: its internal storage and USB keys / SD cards (the whole file system only when the head unit
 * allows root files), folders first. A file is saved on the phone (Android's picker chooses where), renamed or deleted; a
 * phone file is sent into the folder shown, never over another without asking. Copies go on when this screen is left
 * ([Transfers]). Back goes to the parent folder.
 */
@Composable
fun FilesTab(link: UnitLink) {
    val context = LocalContext.current
    val client = BridgeClient.get(context)
    val scope = rememberCoroutineScope()
    val transfers = remember { Transfers.get(context) }
    val transfer by transfers.current.collectAsStateWithLifecycle()
    val sent by transfers.sent.collectAsStateWithLifecycle()
    var roots by remember { mutableStateOf(listOf(HOME to "internal")) }
    var path by rememberSaveable { mutableStateOf(HOME) }
    var entries by remember(path) { mutableStateOf<List<RemoteFile>?>(null) }
    var menu by remember { mutableStateOf<String?>(null) }
    var renaming by rememberSaveable { mutableStateOf<String?>(null) }
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    var newFolder by rememberSaveable { mutableStateOf(false) }
    var saving by rememberSaveable { mutableStateOf<String?>(null) }
    var clash by remember { mutableStateOf<Clash?>(null) }

    LaunchedEffect(link.connected) {
        if (link.connected) attempt { Remote.roots(client) }.onSuccess { if (it.isNotEmpty()) roots = it }
    }
    val loading = rememberLoading(link.connected, path, sent) { entries = Remote.list(client, path) }
    val taken = entries.orEmpty().map { it.name }
    val atRoot = path == "/" || roots.any { it.first == path }

    fun child(name: String) = if (path == "/") "/$name" else "$path/$name"

    fun up() {
        path = path.substringBeforeLast('/').ifEmpty { "/" }
    }
    BackHandler(!atRoot) { up() }

    fun change(block: suspend () -> Unit) {
        scope.launch {
            attempt { block() }.onFailure(Notices::failed)
            loading.retry()
        }
    }
    val save =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
            val from = saving
            saving = null
            if (uri != null && from != null) transfers.download(from, uri)
        }
    val pick =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            val (name, size) = describe(context, uri)
            if (taken.any { it.equals(name, ignoreCase = true) }) clash = Clash(uri, name, size) else transfers.upload(uri, size, child(name))
        }

    fun saveOnPhone(name: String) {
        saving = child(name)
        save.launch(name)
    }
    PageList {
        // Always there: an item added above the first one shown would stay out of sight.
        item(key = "top") {
            Column {
                if (roots.size > 1) {
                    val options =
                        roots.map { (p, kind) ->
                            when (kind) {
                                "internal" -> Option(p, stringResource(R.string.files_internal), Icons.Default.PhoneAndroid)
                                "system" -> Option(p, stringResource(R.string.files_root), Icons.Default.Warning)
                                else -> Option(p, p.substringAfterLast('/'), Icons.Default.Usb)
                            }
                        }
                    val here = roots.map { it.first }.filter { path == it || path.startsWith("$it/") || it == "/" }.maxByOrNull { it.length }
                    Box(Modifier.padding(bottom = 8.dp)) { Choice(options, here, stringResource(R.string.files_storage)) { path = it } }
                }
                if (link.info?.rootFiles == true && !path.startsWith("/sdcard") && !path.startsWith("/storage")) {
                    StatusCard(stringResource(R.string.files_root_warning), Tone.WARNING)
                }
            }
        }
        item(key = "path") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!atRoot) IconKey(Icons.Default.ArrowUpward, stringResource(R.string.files_parent), ::up)
                Text(
                    path,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.StartEllipsis,
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                )
                IconKey(Icons.Default.Refresh, stringResource(R.string.refresh), loading.retry, enabled = link.connected && !loading.busy)
            }
        }
        item(key = "actions") {
            FlowRow(Modifier.padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val ready = entries != null && link.connected
                ActionButton(stringResource(R.string.files_upload), { pick.launch(arrayOf("*/*")) }, icon = Icons.Default.Upload, enabled = ready && transfer == null)
                ActionButton(stringResource(R.string.files_new_folder), { newFolder = true }, icon = Icons.Default.CreateNewFolder, emphasis = Emphasis.OUTLINED, enabled = ready)
            }
        }
        loadingState(loading, entries == null, R.string.reading)
        val list = entries.orEmpty()
        if (entries?.isEmpty() == true) item(key = "none") { Nothing(stringResource(R.string.files_empty)) }
        items(list.size, key = { "f/${list[it].name}" }) { i ->
            val f = list[i]
            FileLine(
                f,
                i,
                list.size,
                menu == f.name,
                { menu = if (it) f.name else null },
                canSave = transfer == null && link.connected,
                open = { if (f.dir) path = child(f.name) else saveOnPhone(f.name) },
                save = { saveOnPhone(f.name) },
                rename = { renaming = f.name },
                delete = { deleting = f.name },
            )
        }
    }
    val used = stringResource(R.string.files_taken)

    fun badName(
        name: String,
        except: String?,
    ): String? = if (taken.any { it != except && it.equals(name, ignoreCase = true) }) used else null

    fun goodName(name: String) = name.isNotEmpty() && name != "." && name != ".." && '/' !in name
    renaming?.let { old ->
        TextDialog(stringResource(R.string.files_rename), old, { renaming = null }, error = { badName(it, old) }, valid = { goodName(it) && it != old }) { name ->
            renaming = null
            change { Remote.simple(client, "fs.rename", "from" to child(old), "to" to child(name)) }
        }
    }
    if (newFolder) {
        TextDialog(stringResource(R.string.files_new_folder), "", { newFolder = false }, error = { badName(it, null) }, valid = ::goodName) { name ->
            newFolder = false
            change { Remote.simple(client, "fs.mkdir", "path" to child(name)) }
        }
    }
    deleting?.let { name ->
        val dir = entries?.firstOrNull { it.name == name }?.dir == true
        ConfirmDialog(
            stringResource(R.string.files_delete_title, name),
            stringResource(if (dir) R.string.files_delete_dir else R.string.files_delete_file),
            stringResource(R.string.files_delete),
            { deleting = null },
            danger = true,
        ) {
            deleting = null
            change { Remote.simple(client, "fs.delete", "path" to child(name), timeoutMs = 120_000) }
        }
    }
    clash?.let { c ->
        fun send(name: String) {
            clash = null
            transfers.upload(c.uri, c.size, child(name))
        }
        AlertDialog(
            onDismissRequest = { clash = null },
            title = { Text(stringResource(R.string.files_exists, c.name)) },
            confirmButton = {
                ActionButton(stringResource(R.string.files_replace), { send(c.name) }, emphasis = Emphasis.TEXT, danger = true)
                ActionButton(stringResource(R.string.files_keep_both), { send(Remote.freeName(c.name, taken)) }, emphasis = Emphasis.FILLED)
            },
            dismissButton = { ActionButton(stringResource(android.R.string.cancel), { clash = null }, emphasis = Emphasis.TEXT) },
        )
    }
}

private const val HOME = "/sdcard"

/** Name (safe as a file name) and size of a document of the phone, -1 when it does not say. */
private fun describe(
    context: Context,
    uri: Uri,
): Pair<String, Long> {
    val said =
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) to (if (c.isNull(1)) -1L else c.getLong(1)) else null
            }
        }.getOrNull()
    val name = (said?.first ?: "file").replace('/', '_').trim().takeIf { it.isNotEmpty() && it != "." && it != ".." } ?: "file"
    return name to (said?.second ?: -1L)
}

@Composable
private fun FileLine(
    f: RemoteFile,
    index: Int,
    count: Int,
    menuOpen: Boolean,
    setMenu: (Boolean) -> Unit,
    canSave: Boolean,
    open: () -> Unit,
    save: () -> Unit,
    rename: () -> Unit,
    delete: () -> Unit,
) {
    val context = LocalContext.current
    val c = MaterialTheme.colorScheme
    val details =
        listOfNotNull(
            if (f.dir) null else Labels.bytes(context, f.size),
            if (f.mtime > 0) DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(f.mtime * 1000)) else null,
        )
    Line(
        f.name,
        index,
        count,
        text = details.joinToString(" · "),
        icon = if (f.dir) Icons.Default.Folder else Icons.AutoMirrored.Filled.InsertDriveFile,
        iconTint = if (f.dir) c.primary else c.onSurfaceVariant,
        maxLines = 2,
        enabled = f.dir || canSave,
        trailing = {
            Box {
                IconKey(Icons.Default.MoreVert, stringResource(R.string.files_actions, f.name), { setMenu(true) })
                ActionMenu(
                    menuOpen,
                    { setMenu(false) },
                    listOfNotNull(
                        if (f.dir) null else MenuAction(stringResource(R.string.files_download), Icons.Default.Download, canSave, save),
                        MenuAction(stringResource(R.string.files_rename), Icons.Default.DriveFileRenameOutline, run = rename),
                        MenuAction(stringResource(R.string.files_delete), Icons.Default.Delete, run = delete),
                    ),
                )
            }
        },
        onClick = open,
    )
}
