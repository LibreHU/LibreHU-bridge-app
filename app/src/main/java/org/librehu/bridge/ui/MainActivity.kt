package org.librehu.bridge.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.ui.unit.sp
import androidx.compose.material3.LocalTextStyle
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumFlexibleTopAppBar
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import org.librehu.bridge.R
import org.librehu.bridge.data.BridgeClient
import org.librehu.bridge.data.HeadUnit
import org.librehu.bridge.data.Notices
import org.librehu.bridge.data.Pairing
import org.librehu.bridge.data.Units

/** LibreHU's phone app: pairs with head units (QR code or Bluetooth) and shows what their service describes. */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent { BridgeTheme { App() } }
    }
}

internal enum class Kind { HOME, UNIT, PAGE, EDITOR, AUTO, INFO }

/** One screen of the back stack; [unit] is a head unit's fingerprint, [item] the setting of a page to show first. */
internal data class Place(
    val kind: Kind,
    val unit: String = "",
    val page: String = "",
    val title: String = "",
    val item: String = "",
) {
    val key get() = "$kind/$unit/$page"
}

/** The back stack comes back after a rotation, or when Android had stopped the app. */
private val PlacesSaver =
    listSaver<List<Place>, String>(
        save = { l -> l.flatMap { listOf(it.kind.name, it.unit, it.page, it.title, it.item) } },
        restore = { l -> l.chunked(5).map { (k, u, p, t, i) -> Place(Kind.valueOf(k), u, p, t, i) } },
    )

/** Phone turned sideways: little height, the bars leave it to the content. */
@Composable
internal fun sideways() = LocalConfiguration.current.let { it.screenWidthDp > it.screenHeightDp && it.screenHeightDp < 600 }

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun App() {
    val context = LocalContext.current
    val client = BridgeClient.get(context)
    val store = Units.get(context)
    val units by store.units.collectAsStateWithLifecycle()
    val pairing by Pairing.state.collectAsStateWithLifecycle()
    var stack by rememberSaveable(stateSaver = PlacesSaver) { mutableStateOf(listOf(Place(Kind.HOME))) }
    val kept = rememberSaveableStateHolder()

    fun open(p: Place) {
        if (stack.last().key != p.key) stack = stack + p
    }

    fun back() {
        if (stack.size < 2) return
        kept.removeState(stack.last().key)
        stack = stack.dropLast(1)
    }

    fun home() {
        stack.drop(1).forEach { kept.removeState(it.key) }
        stack = stack.take(1)
    }
    val here = stack.last()
    val unit = units.firstOrNull { it.fingerprint == here.unit }
    // A head unit just paired opens; the screens of one that was forgotten close.
    LaunchedEffect(pairing.paired) {
        val fp = pairing.paired ?: return@LaunchedEffect
        Pairing.opened()
        home()
        open(Place(Kind.UNIT, fp))
    }
    LaunchedEffect(here, unit == null) { if (here.unit.isNotEmpty() && unit == null) home() }
    // Linked as long as a screen of this head unit is shown; closed a while after.
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(here.unit) {
        Notices.clear()
        val u = units.firstOrNull { it.fingerprint == here.unit } ?: return@LaunchedEffect
        store.use(u.fingerprint)
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { client.keep(store.units.value.firstOrNull { it.fingerprint == u.fingerprint } ?: u) }
    }
    BackHandler(stack.size > 1) { back() }
    val motion = MaterialTheme.motionScheme
    AnimatedContent(
        targetState = stack,
        modifier = Modifier.fillMaxSize(),
        transitionSpec = {
            val way = if (targetState.size >= initialState.size) 1 else -1
            (slideInHorizontally(motion.defaultSpatialSpec()) { way * it / 4 } + fadeIn(motion.defaultEffectsSpec())) togetherWith
                (slideOutHorizontally(motion.defaultSpatialSpec()) { -way * it / 4 } + fadeOut(motion.fastEffectsSpec()))
        },
        contentKey = { it.last().key },
        label = "place",
    ) { s ->
        val p = s.last()
        kept.SaveableStateProvider(p.key) {
            val u = units.firstOrNull { it.fingerprint == p.unit }
            if (u != null || p.unit.isEmpty()) Show(p, u, ::open, ::back, ::home)
        }
    }
}

@Composable
private fun Show(
    p: Place,
    unit: HeadUnit?,
    open: (Place) -> Unit,
    back: () -> Unit,
    home: () -> Unit,
) {
    val link = unit?.let { rememberUnitLink(it) }
    when (p.kind) {
        Kind.HOME -> Page(stringResource(R.string.app_name), null, large = true) { HomeScreen(open) }
        Kind.INFO -> Page(stringResource(R.string.info_title), back, large = true) { InfoScreen() }
        Kind.AUTO -> Page(stringResource(R.string.aa_title), back, large = true) { AutoScreen() }
        Kind.UNIT ->
            link?.let { l ->
                // Sideways, the rail holds the Back button: no bar.
                Page(l.unit.name, back, bar = !sideways()) {
                    UnitScreen(l, back, home, { id, title, item -> open(Place(Kind.PAGE, l.unit.fingerprint, id, title, item.orEmpty())) }) { open(Place(Kind.EDITOR, l.unit.fingerprint)) }
                }
            }
        Kind.PAGE ->
            link?.let { l ->
                Page(p.title, back, subtitle = l.unit.name) {
                    LinkStatus(l, home)
                    PageScreen(l, p.page, p.item.ifEmpty { null })
                }
            }
        Kind.EDITOR ->
            link?.let { l ->
                Page(stringResource(R.string.tools_android_editor), back, subtitle = l.unit.name) {
                    LinkStatus(l, home)
                    EditorScreen(l)
                }
            }
    }
}

/** A screen under its bar: [large], a title that shrinks as the page scrolls (the app's own pages); a small bar otherwise. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Page(
    title: String,
    back: (() -> Unit)?,
    subtitle: String? = null,
    large: Boolean = false,
    bar: Boolean = true,
    content: @Composable () -> Unit,
) {
    val scroll = if (large) TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState()) else TopAppBarDefaults.pinnedScrollBehavior()
    val name: @Composable () -> Unit = {
        // Long names in a small bar get smaller before they are cut.
        val smaller = if (large) null else TextAutoSize.StepBased(minFontSize = 14.sp, maxFontSize = LocalTextStyle.current.fontSize)
        Text(title, autoSize = smaller, softWrap = false, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    val nav: @Composable () -> Unit = { if (back != null) IconKey(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back), back) }
    val insets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top)
    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        contentWindowInsets = if (bar) WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal) else insets,
        topBar = {
            when {
                !bar -> {}
                large && !sideways() -> MediumFlexibleTopAppBar(name, navigationIcon = nav, windowInsets = insets, scrollBehavior = scroll)
                subtitle != null -> TopAppBar(name, { Text(subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis) }, navigationIcon = nav, windowInsets = insets, scrollBehavior = scroll)
                else -> TopAppBar(name, navigationIcon = nav, windowInsets = insets, scrollBehavior = scroll)
            }
        },
    ) { pad ->
        // Each list ends above the navigation bar and the keyboard (PageList).
        Box(Modifier.padding(pad).consumeWindowInsets(pad).fillMaxSize(), Alignment.TopCenter) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) { content() }
        }
    }
}
