package org.librehu.bridge.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.material3.WideNavigationRail
import androidx.compose.material3.WideNavigationRailItem
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import org.librehu.bridge.R
import org.librehu.bridge.data.BridgeClient
import org.librehu.bridge.data.HeadUnit
import org.librehu.bridge.data.InternetShare
import org.librehu.bridge.data.LinkState
import org.librehu.bridge.data.Notices
import org.librehu.bridge.data.Transfer
import org.librehu.bridge.data.Transfers
import org.librehu.bridge.data.UnitData
import org.librehu.bridge.data.UnitInfo
import org.librehu.bridge.data.attempt
import org.librehu.bridge.data.explain

/** The parts of a head unit's screen, in the navigation bar (a rail when the phone is turned sideways). */
enum class UnitTab(
    val label: Int,
    val icon: ImageVector,
    /** `hello` feature needed (bridge level 2), null for every head unit. */
    val feature: String?,
) {
    HOME(R.string.tab_home, Icons.Default.Speed, null),
    SETTINGS(R.string.tab_settings, Icons.Default.Tune, null),
    APPS(R.string.tab_apps, Icons.Default.Apps, "apps"),
    FILES(R.string.tab_files, Icons.Default.Folder, "files"),
    TOOLS(R.string.tab_tools, Icons.Default.Build, null),
}

/** What a head unit's screens need: its data, and whether it is connected now. */
class UnitLink(
    val unit: HeadUnit,
    val data: UnitData,
    val state: LinkState,
    val info: UnitInfo?,
) {
    val connected get() = (state as? LinkState.Connected)?.unit?.fingerprint == unit.fingerprint
    val onWifi get() = connected && (state as LinkState.Connected).address != null
}

@Composable
fun rememberUnitLink(unit: HeadUnit): UnitLink {
    val client = BridgeClient.get(LocalContext.current)
    val data = remember(unit.fingerprint) { UnitData.of(unit.fingerprint) }
    val state by client.state.collectAsStateWithLifecycle()
    val info by data.info.collectAsStateWithLifecycle()
    return UnitLink(unit, data, state, info)
}

/** What was read ([error]: why not), with [retry]; read when the head unit connects and each time [key] changes. */
class Loading(
    val busy: Boolean,
    val error: Throwable?,
    val retry: () -> Unit,
)

@Composable
fun rememberLoading(
    connected: Boolean,
    vararg key: Any?,
    load: suspend () -> Unit,
): Loading {
    var busy by remember(*key) { mutableStateOf(connected) }
    var error by remember(*key) { mutableStateOf<Throwable?>(null) }
    var tries by remember { mutableIntStateOf(0) }
    LaunchedEffect(connected, tries, *key) {
        if (!connected) {
            busy = false
            return@LaunchedEffect
        }
        busy = true
        error = attempt { load() }.exceptionOrNull()
        busy = false
    }
    return Loading(busy, error) { tries++ }
}

/**
 * One head unit: its dashboard, its settings and those of every LibreHU app (searchable), its apps, its files, and the
 * tools (restarts, logs, Android settings). An older LibreHU-service (bridge level 1) has the first two only: the others
 * say that an update brings the rest.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun UnitScreen(
    link: UnitLink,
    back: () -> Unit,
    pairAgain: () -> Unit,
    openPage: (id: String, title: String, item: String?) -> Unit,
    openEditor: () -> Unit,
) {
    val client = BridgeClient.get(LocalContext.current)
    var tab by rememberSaveable(link.unit.fingerprint) { mutableStateOf(UnitTab.HOME) }
    LaunchedEffect(link.connected) { if (link.connected) attempt { link.data.loadInfo(client) } }
    val kept = rememberSaveableStateHolder()
    val content: @Composable (Modifier) -> Unit = { m ->
        Column(m) {
            LinkStatus(link, pairAgain)
            val motion = MaterialTheme.motionScheme
            AnimatedContent(tab, Modifier.weight(1f), { fadeIn(motion.defaultEffectsSpec()) togetherWith fadeOut(motion.fastEffectsSpec()) }, label = "tab") { t ->
                kept.SaveableStateProvider(t.name) {
                    Box(Modifier.fillMaxSize(), Alignment.TopCenter) {
                        when {
                            t.feature != null && link.info?.has(t.feature) == false -> Nothing(stringResource(R.string.update_service))
                            t == UnitTab.HOME -> Dashboard(link)
                            t == UnitTab.SETTINGS -> SettingsTab(link, openPage)
                            t == UnitTab.APPS -> AppsTab(link)
                            t == UnitTab.FILES -> FilesTab(link)
                            else -> ToolsTab(link, openEditor)
                        }
                    }
                }
            }
        }
    }
    if (sideways()) {
        Row(Modifier.fillMaxSize()) {
            WideNavigationRail(
                header = { IconKey(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back), back) },
                windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom),
                contentPadding = PaddingValues(0.dp),
            ) {
                // Five tabs and Back are higher than a small phone turned sideways: they scroll, the chosen one in sight.
                Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
                    UnitTab.entries.forEach { t ->
                        val sight = remember { BringIntoViewRequester() }
                        LaunchedEffect(tab == t) { if (tab == t) sight.bringIntoView() }
                        WideNavigationRailItem(
                            selected = tab == t,
                            onClick = { tab = t },
                            icon = { Icon(t.icon, null) },
                            label = { TabName(t) },
                            railExpanded = false,
                            modifier = Modifier.bringIntoViewRequester(sight),
                        )
                    }
                }
            }
            content(Modifier.weight(1f).fillMaxHeight())
        }
    } else {
        Column(Modifier.fillMaxSize()) {
            val bar = WindowInsets.navigationBars.only(WindowInsetsSides.Bottom)
            content(Modifier.weight(1f).fillMaxWidth().consumeWindowInsets(bar))
            ShortNavigationBar(windowInsets = bar) {
                UnitTab.entries.forEach { t ->
                    ShortNavigationBarItem(selected = tab == t, onClick = { tab = t }, icon = { Icon(t.icon, null) }, label = { TabName(t) })
                }
            }
        }
    }
}

/** The name of a tab on one line, smaller rather than cut (130 % font on a narrow phone). */
@Composable
private fun TabName(t: UnitTab) =
    Text(
        stringResource(t.label),
        maxLines = 1,
        softWrap = false,
        textAlign = TextAlign.Center,
        autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = MaterialTheme.typography.labelMedium.fontSize),
    )

/** The state of the link, what failed last and the copy under way, above every screen of a head unit. */
@Composable
fun LinkStatus(
    link: UnitLink,
    pairAgain: () -> Unit,
) {
    val context = LocalContext.current
    val client = BridgeClient.get(context)
    val transfers = remember { Transfers.get(context) }
    val transfer by transfers.current.collectAsStateWithLifecycle()
    val failed by Notices.error.collectAsStateWithLifecycle()
    val internet by InternetShare.get(context).using.collectAsStateWithLifecycle()
    val shown = !link.connected || failed != null || transfer != null || internet
    Column(Modifier.fillMaxWidth().padding(start = PAGE, end = PAGE, top = if (shown) 8.dp else 0.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
        val m = Modifier.widthIn(max = READING)
        val s = link.state
        when {
            link.connected -> {}
            s is LinkState.Failed ->
                StatusCard(s.cause.explain(context), Tone.ERROR, m) {
                    ActionButton(stringResource(R.string.retry), client::tryNow, icon = Icons.Default.Refresh, emphasis = Emphasis.TEXT)
                    if (s.cause.error.pairAgain) ActionButton(stringResource(R.string.pair_again), pairAgain, emphasis = Emphasis.FILLED)
                }
            else -> StatusCard(stringResource(R.string.connecting, link.unit.name), Tone.BUSY, m)
        }
        failed?.let { StatusCard(it.explain(context), Tone.ERROR, m, onClose = Notices::clear) }
        transfer?.let { TransferPanel(it, transfers::cancel) }
        if (internet) InternetPanel()
    }
}

/** The head unit downloads its updates through this phone: how much passed, and what the person has to do. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun InternetPanel() =
    Panel(Modifier.widthIn(max = READING).keepScreenOn()) {
        val context = LocalContext.current
        val passed by produceState(0L) {
            while (true) {
                value = InternetShare.get(context).passed
                delay(500)
            }
        }
        Column {
            Text(stringResource(R.string.internet_using), style = MaterialTheme.typography.bodyLarge)
            Text(
                stringResource(R.string.internet_stay, Labels.bytes(context, passed)),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        LinearWavyProgressIndicator(Modifier.fillMaxWidth())
    }

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun TransferPanel(
    t: Transfer,
    cancel: () -> Unit,
) = Panel(Modifier.widthIn(max = READING).keepScreenOn()) {
    val context = LocalContext.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(if (t.upload) R.string.files_sending else R.string.files_receiving, t.name),
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.MiddleEllipsis,
            )
            Text(
                if (t.total > 0) "${Labels.bytes(context, t.done)} / ${Labels.bytes(context, t.total)}" else Labels.bytes(context, t.done),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconKey(Icons.Default.Close, stringResource(android.R.string.cancel), cancel)
    }
    val f = t.fraction
    if (f != null) LinearWavyProgressIndicator({ f }, Modifier.fillMaxWidth()) else LinearWavyProgressIndicator(Modifier.fillMaxWidth())
}

/** A page's list: margins, and a width that stays readable on a large screen. */
@Composable
fun PageList(
    state: LazyListState = rememberLazyListState(),
    content: LazyListScope.() -> Unit,
) = LazyColumn(
    Modifier.widthIn(max = READING).fillMaxSize(),
    state,
    contentPadding = PaddingValues(start = PAGE, end = PAGE, top = 8.dp, bottom = 24.dp),
    verticalArrangement = Arrangement.spacedBy(LINE_GAP),
) {
    content()
    item(key = "bottom") { BottomRoom() }
}

/** The system's bar and the keyboard, under the last line of a list. */
@Composable
fun BottomRoom() = Spacer(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)))

/** Error of a list with its button, or the wait while there is nothing to show yet. */
fun LazyListScope.loadingState(
    loading: Loading,
    empty: Boolean,
    wait: Int,
) {
    val e = loading.error
    if (e != null) {
        item(key = "error") {
            StatusCard(e.explain(LocalContext.current), Tone.ERROR) {
                ActionButton(stringResource(R.string.retry), loading.retry, icon = Icons.Default.Refresh, emphasis = Emphasis.TEXT)
            }
        }
    } else if (empty && loading.busy) {
        item(key = "wait") { Waiting(stringResource(wait)) }
    }
}
