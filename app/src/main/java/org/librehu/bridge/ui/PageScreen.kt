package org.librehu.bridge.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.WavyProgressIndicatorDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import org.librehu.bridge.R
import org.librehu.bridge.data.BridgeClient
import org.librehu.bridge.data.Notices
import org.librehu.bridge.data.attempt
import kotlin.math.roundToInt

/** Settings of one section of a page, under its title. */
private class Group(
    val title: String,
    val items: List<JsonObject>,
)

/**
 * One page of settings as the head unit describes it: each item drawn from its type (info, switch, slider, choice, text,
 * button), each change sent at once and the item redrawn from the answer. [focus]: the item the search found.
 */
@Composable
fun PageScreen(
    link: UnitLink,
    pageId: String,
    focus: String?,
) {
    val client = BridgeClient.get(LocalContext.current)
    val scope = rememberCoroutineScope()
    val all by link.data.items.collectAsStateWithLifecycle()
    val items = all[pageId]
    val loading = rememberLoading(link.connected, pageId) { link.data.loadPage(client, pageId) }
    // Bumped when a change was refused: the controls go back to what the head unit has.
    var refused by remember { mutableIntStateOf(0) }
    // Item whose dialog is open, by its id: the list may change under it.
    var dialog by rememberSaveable { mutableStateOf<String?>(null) }
    var reread by remember { mutableStateOf<Job?>(null) }

    fun send(
        item: JsonObject,
        value: JsonElement?,
    ) {
        scope.launch {
            attempt { link.data.send(client, pageId, item.s("id"), value) }
                .onFailure {
                    refused++
                    Notices.failed(it)
                }.onSuccess {
                    // Options that depend on this one (a mode, an on / off) appear or go: the page again, once for
                    // several changes in a row.
                    reread?.cancel()
                    reread =
                        scope.launch {
                            delay(REREAD_MS)
                            attempt { link.data.loadPage(client, pageId) }
                        }
                }
        }
    }
    val refresh by link.data.refresh.collectAsStateWithLifecycle()
    val every = refresh[pageId]
    val life = LocalLifecycleOwner.current
    LaunchedEffect(every, link.connected) {
        if (every == null || !link.connected) return@LaunchedEffect
        life.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                delay(every)
                attempt { link.data.loadPage(client, pageId) }
            }
        }
    }
    val groups = remember(items) { groups(items.orEmpty()) }
    val list = rememberLazyListState()
    var found by rememberSaveable { mutableStateOf(focus == null) }
    LaunchedEffect(groups) {
        if (found || groups.isEmpty()) return@LaunchedEffect
        found = true
        var at = 0
        for (g in groups) {
            if (g.title.isNotEmpty()) at++
            val i = g.items.indexOfFirst { it.s("id") == focus }
            if (i >= 0) {
                list.scrollToItem((at + i - 1).coerceAtLeast(0))
                break
            }
            at += g.items.size
        }
    }
    PageList(list) {
        loadingState(loading, items == null, R.string.reading)
        groups.forEachIndexed { g, group ->
            if (group.title.isNotEmpty()) item(key = "s$g/${group.title}") { SectionTitle(group.title) }
            items(group.items.size, key = { "$g/$it/${group.items[it].s("id")}" }) { i ->
                val item = group.items[i]
                Setting(item, i, group.items.size, refused, open = { dialog = item.s("id") }) { send(item, it) }
            }
        }
        if (items?.isEmpty() == true) item(key = "none") { Nothing(stringResource(R.string.settings_none)) }
    }
    val asked = items?.firstOrNull { dialog != null && it.s("id") == dialog } ?: return
    val close = { dialog = null }
    when (asked.s("type")) {
        "text" ->
            TextDialog(asked.s("label"), asked.s("value"), close, max = asked.int("max") ?: 64) {
                close()
                send(asked, JsonPrimitive(it))
            }
        "slider" -> {
            val scale = asked.scale()
            TextDialog(
                asked.s("label"),
                asked.s("value"),
                close,
                number = true,
                help = "${scale.min} – ${scale.max} ${asked.s("unit")}".trim(),
                valid = { t -> t.toIntOrNull()?.let { it in scale.min..scale.max } == true },
            ) {
                close()
                send(asked, JsonPrimitive(scale.nearest(it.toDouble())))
            }
        }
        "button" ->
            ConfirmDialog(asked.s("label"), asked.s("hint").ifEmpty { stringResource(R.string.confirm_action) }, stringResource(android.R.string.ok), close) {
                close()
                send(asked, null)
            }
    }
}

private const val REREAD_MS = 400L

private fun groups(items: List<JsonObject>): List<Group> {
    val out = ArrayList<Pair<String, MutableList<JsonObject>>>()
    for (it in items) {
        if (it.s("type") == "section") {
            out += it.s("label") to mutableListOf()
        } else {
            if (out.isEmpty()) out += "" to mutableListOf()
            out.last().second += it
        }
    }
    return out.filter { it.second.isNotEmpty() }.map { Group(it.first, it.second) }
}

private fun JsonObject.int(k: String): Int? = (this[k] as? JsonPrimitive)?.let { it.intOrNull ?: it.doubleOrNull?.roundToInt() }

private fun JsonObject.scale() = Scale(int("min") ?: 0, int("max") ?: 100, int("step") ?: 1)

@Composable
private fun Setting(
    item: JsonObject,
    index: Int,
    count: Int,
    refused: Int,
    open: () -> Unit,
    set: (JsonElement?) -> Unit,
) {
    val label = item.s("label")
    val value = item["value"] as? JsonPrimitive
    val hint = item.s("hint")
    when (item.s("type")) {
        "switch" -> SwitchLine(label, value?.booleanOrNull == true, index, count, hint) { set(JsonPrimitive(it)) }
        "text" -> Line(label, index, count, text = value?.contentOrNull.orEmpty().ifEmpty { "—" }, trailing = { Icon(Icons.Default.Edit, null) }, onClick = open)
        "slider" -> SliderSetting(item, index, count, refused, open) { set(JsonPrimitive(it)) }
        "choice" ->
            ControlLine(index, count, label) {
                if (hint.isNotEmpty()) LongText(hint)
                val options = (item["options"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.map { Option(it.s("v"), it.s("l")) }
                Choice(options, value?.contentOrNull, label) { set(JsonPrimitive(it)) }
            }
        "button" ->
            ControlLine(index, count) {
                val confirm = (item["confirm"] as? JsonPrimitive)?.booleanOrNull == true
                ActionButton(label, { if (confirm) open() else set(null) })
                if (hint.isNotEmpty() && !confirm) LongText(hint)
            }
        else -> {
            val text = value?.contentOrNull.orEmpty()
            val bar = (item["progress"] as? JsonPrimitive)?.floatOrNull
            if (bar != null) {
                ControlLine(index, count, label) {
                    if (text.isNotEmpty()) LongText(text)
                    ProgressBar(bar, Modifier.fillMaxWidth().padding(top = if (text.isEmpty()) 8.dp else 4.dp))
                }
            } else if (text.isEmpty()) ControlLine(index, count) { LongText(label) } else Line(label, index, count, text = text)
        }
    }
}

/** How far something under way is: 0 to 1, below 0 while the share is not known. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ProgressBar(
    share: Float,
    modifier: Modifier,
) {
    if (share < 0) {
        LinearWavyProgressIndicator(modifier)
    } else {
        val shown by animateFloatAsState(share.coerceIn(0f, 1f), WavyProgressIndicatorDefaults.ProgressAnimationSpec, label = "progress")
        LinearWavyProgressIndicator({ shown }, modifier)
    }
}

/** A value on a slider: its figure opens the keyboard, − and + move it by one step when the finger is not exact enough. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SliderSetting(
    item: JsonObject,
    index: Int,
    count: Int,
    refused: Int,
    open: () -> Unit,
    set: (Int) -> Unit,
) {
    val label = item.s("label")
    val value = item.int("value")
    val scale = remember(item) { item.scale() }
    var pos by remember(value, refused) { mutableIntStateOf(value ?: scale.min) }
    val scope = rememberCoroutineScope()
    var later by remember { mutableStateOf<Job?>(null) }
    // As the head unit writes it ("+4 dB", "2.5 s"), or the raw number while it moves.
    val shown = item.s("display").takeIf { it.isNotEmpty() && pos == value } ?: "$pos ${item.s("unit")}".trim()

    fun step(up: Boolean) {
        pos = scale.next(pos, up)
        later?.cancel()
        later =
            scope.launch {
                delay(STEP_MS)
                set(pos)
            }
    }
    val name = stringResource(R.string.value_edit, label, shown)
    ControlLine(
        index,
        count,
        label,
        trailing = { ActionButton(shown, open, Modifier.semantics { contentDescription = name }, emphasis = Emphasis.TEXT) },
    ) {
        if (item.s("hint").isNotEmpty()) LongText(item.s("hint"))
        val fine = scale.stops == 0 && scale.count > 2
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (fine) IconKey(Icons.Default.Remove, stringResource(R.string.value_less, label), { step(false) }, enabled = pos > scale.min)
            ValueSlider(pos, scale, label, shown, Modifier.weight(1f), onChange = { pos = it }) {
                later?.cancel()
                if (it != value) set(it)
            }
            if (fine) IconKey(Icons.Default.Add, stringResource(R.string.value_more, label), { step(true) }, enabled = pos < scale.max)
        }
    }
}

/** Several presses on + or − are one change. */
private const val STEP_MS = 400L

// --- Dialogs -------------------------------------------------------------------------------------------------------

/** A line to type; OK only when it is [valid], [help] or [error] under it. */
@Composable
fun TextDialog(
    title: String,
    initial: String,
    onDismiss: () -> Unit,
    max: Int = 255,
    number: Boolean = false,
    help: String? = null,
    error: (String) -> String? = { null },
    valid: (String) -> Boolean = { true },
    onDone: (String) -> Unit,
) {
    var text by rememberSaveable(title) { mutableStateOf(initial) }
    val wrong = error(text.trim())
    val ok = wrong == null && valid(text.trim())
    val under = wrong ?: help
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.take(max) },
                singleLine = true,
                isError = wrong != null,
                supportingText = under?.let { { Text(it) } },
                keyboardOptions = KeyboardOptions(keyboardType = if (number) KeyboardType.Number else KeyboardType.Text, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (ok) onDone(text.trim()) }),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = title },
            )
        },
        confirmButton = { ActionButton(stringResource(android.R.string.ok), { onDone(text.trim()) }, emphasis = Emphasis.TEXT, enabled = ok) },
        dismissButton = { ActionButton(stringResource(android.R.string.cancel), onDismiss, emphasis = Emphasis.TEXT) },
    )
}

/** Asks before an action that cuts or erases something. */
@Composable
fun ConfirmDialog(
    title: String,
    text: String,
    action: String,
    onDismiss: () -> Unit,
    danger: Boolean = false,
    onDone: () -> Unit,
) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(title) },
    text = { Text(text, style = MaterialTheme.typography.bodyMedium) },
    confirmButton = { ActionButton(action, onDone, emphasis = Emphasis.FILLED, danger = danger) },
    dismissButton = { ActionButton(stringResource(android.R.string.cancel), onDismiss, emphasis = Emphasis.TEXT) },
)
