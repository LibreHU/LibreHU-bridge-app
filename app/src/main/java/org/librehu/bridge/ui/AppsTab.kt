package org.librehu.bridge.ui

import android.content.Context
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ScreenShare
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.DropdownMenuGroup
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenuPopup
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import org.librehu.bridge.R
import org.librehu.bridge.data.BridgeClient
import org.librehu.bridge.data.Notices
import org.librehu.bridge.data.Remote
import org.librehu.bridge.data.RemoteApp
import org.librehu.bridge.data.attempt
import org.librehu.bridge.data.explain

/**
 * The head unit's apps in a grid with their icons: search, system apps shown or not, a touch starts it there. With the
 * shared screen (LibreHU-service with root, Wi-Fi link), the head unit's screen here too, and each app opened there or
 * here (started on the head unit, its screen shown on this phone: for the passenger).
 */
@Composable
fun AppsTab(link: UnitLink) {
    val context = LocalContext.current
    val client = BridgeClient.get(context)
    val scope = rememberCoroutineScope()
    val apps by link.data.apps.collectAsStateWithLifecycle()
    val loading = rememberLoading(link.connected) { if (link.data.apps.value == null) link.data.loadApps(client) }
    var query by rememberSaveable { mutableStateOf("") }
    var system by rememberSaveable { mutableStateOf(false) }
    var menu by remember { mutableStateOf<String?>(null) }
    var again by remember { mutableStateOf(false) }
    val canShare = link.info?.has("screen") == true && link.info.root && link.onWifi

    fun launch(
        a: RemoteApp,
        here: Boolean,
    ) {
        menu = null
        scope.launch {
            attempt { Remote.simple(client, "launch", "pkg" to a.pkg) }
                .onSuccess { if (here) ScreenActivity.open(context, link.unit) else say(context, R.string.apps_started, a.label) }
                .onFailure(Notices::failed)
        }
    }

    fun refresh() {
        again = true
        scope.launch {
            attempt { link.data.loadApps(client) }.onFailure(Notices::failed)
            again = false
        }
    }
    val q = query.trim()
    val shown = apps.orEmpty().filter { (system || !it.system) && (q.isEmpty() || it.label.contains(q, true) || it.pkg.contains(q, true)) }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(96.dp),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = PAGE, end = PAGE, top = 8.dp, bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "top", span = { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SearchField(query, stringResource(R.string.apps_search)) { query = it }
                if (canShare) {
                    Panel {
                        ActionButton(stringResource(R.string.apps_screen), { ScreenActivity.open(context, link.unit) }, Modifier.fillMaxWidth(), Icons.AutoMirrored.Filled.ScreenShare, height = MEDIUM)
                        LongText(stringResource(R.string.apps_screen_hint))
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FilterChip(
                        selected = system,
                        onClick = { system = !system },
                        label = { Text(stringResource(R.string.apps_system)) },
                        leadingIcon = if (system) ({ Icon(Icons.Default.Check, null, Modifier.size(FilterChipDefaults.IconSize)) }) else null,
                    )
                    Box(Modifier.weight(1f))
                    IconKey(Icons.Default.Refresh, stringResource(R.string.refresh), ::refresh, enabled = link.connected && !again)
                }
                loading.error?.let {
                    StatusCard(it.explain(context), Tone.ERROR) {
                        ActionButton(stringResource(R.string.retry), loading.retry, icon = Icons.Default.Refresh, emphasis = Emphasis.TEXT)
                    }
                }
                if (again || apps == null && loading.busy) Waiting(stringResource(R.string.reading))
                if (apps != null && shown.isEmpty()) Nothing(if (q.isEmpty()) stringResource(R.string.apps_none) else stringResource(R.string.settings_nothing, q))
            }
        }
        items(shown.size, key = { shown[it].pkg }) { i ->
            val a = shown[i]
            AppTile(a, menu == a.pkg, { menu = null }, enabled = link.connected, onClick = { if (canShare) menu = a.pkg else launch(a, false) }) { here -> launch(a, here) }
        }
        item(key = "bottom", span = { GridItemSpan(maxLineSpan) }) { BottomRoom() }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AppTile(
    a: RemoteApp,
    open: Boolean,
    close: () -> Unit,
    enabled: Boolean,
    onClick: () -> Unit,
    launch: (here: Boolean) -> Unit,
) {
    // Decoded when the tile is first shown, away from the list's drawing.
    val icon by produceState(a.icon, a) { value = a.decode() }
    Box {
        Surface(onClick, Modifier.fillMaxWidth().semantics { role = Role.Button }, enabled, MaterialTheme.shapes.largeIncreased, color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.padding(8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
                val b = icon
                if (b != null) Image(b.asImageBitmap(), null, Modifier.size(56.dp)) else Icon(Icons.Default.Android, null, Modifier.size(56.dp), MaterialTheme.colorScheme.primary)
                Text(
                    a.label,
                    style = MaterialTheme.typography.labelLarge,
                    // One long word gets smaller instead of being cut in its middle.
                    autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = MaterialTheme.typography.labelLarge.fontSize),
                    softWrap = ' ' in a.label.trim(),
                    minLines = 2,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }
        }
        ActionMenu(
            open,
            close,
            listOf(
                MenuAction(stringResource(R.string.apps_open_unit), Icons.Default.DirectionsCar) { launch(false) },
                MenuAction(stringResource(R.string.apps_open_here), Icons.Default.PhoneAndroid) { launch(true) },
            ),
        )
    }
}

class MenuAction(
    val label: String,
    val icon: ImageVector,
    val enabled: Boolean = true,
    val run: () -> Unit,
)

/** Actions on one thing, in the Expressive menu. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ActionMenu(
    open: Boolean,
    close: () -> Unit,
    actions: List<MenuAction>,
) = DropdownMenuPopup(open, close) {
    DropdownMenuGroup(shapes = MenuDefaults.groupShapes()) {
        actions.forEachIndexed { i, a ->
            DropdownMenuItem(
                onClick = {
                    close()
                    a.run()
                },
                text = { Text(a.label) },
                shape = MenuDefaults.itemShape(i, actions.size).shape,
                leadingIcon = { Icon(a.icon, null) },
                enabled = a.enabled,
            )
        }
    }
}

/** What worked, in passing. */
fun say(
    context: Context,
    @StringRes text: Int,
    vararg args: Any,
) = Toast.makeText(context, context.getString(text, *args), Toast.LENGTH_LONG).show()
