package org.librehu.bridge.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CropSquare
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.VerticalFloatingToolbar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import org.librehu.bridge.R
import org.librehu.bridge.data.BridgeClient
import org.librehu.bridge.data.HeadUnit
import org.librehu.bridge.data.LinkError
import org.librehu.bridge.data.LinkException
import org.librehu.bridge.data.LinkState
import org.librehu.bridge.data.Remote.bool
import org.librehu.bridge.data.Remote.long
import org.librehu.bridge.data.Remote.obj
import org.librehu.bridge.data.Units
import org.librehu.bridge.data.attempt
import org.librehu.bridge.data.explain
import org.librehu.bridge.screen.ScreenDecoder

/**
 * The head unit's screen on the phone, touched from here: for the passenger. LibreHU-service shares it over Wi-Fi
 * (root on the head unit): H.264 decoded into a SurfaceView, the fingers and the Back / Home / recent apps keys sent
 * back. The share runs while this screen is shown, and comes back with the link after a loss; the head unit's screen
 * stays as it is for the driver.
 */
class ScreenActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val fp = intent.getStringExtra(UNIT)
        val unit = Units.get(this).units.value.firstOrNull { it.fingerprint == fp }
        if (unit == null) {
            finish()
            return
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent { BridgeTheme { ScreenView(unit, onClose = ::finish) } }
    }

    companion object {
        private const val UNIT = "unit"

        fun open(
            context: Context,
            unit: HeadUnit,
        ) = context.startActivity(Intent(context, ScreenActivity::class.java).putExtra(UNIT, unit.fingerprint))
    }
}

/**
 * Frames of one share: kept until the video's surface and size are known (the first frames, SPS / PPS and key frame,
 * may arrive before the answer to `screen.start`), then decoded.
 */
private class ScreenSession(
    private val client: BridgeClient,
    private val onStopped: (Throwable?) -> Unit,
) : BridgeClient.ScreenSink {
    private val early = ArrayList<ByteArray>()
    private var decoder: ScreenDecoder? = null

    override fun frame(data: ByteArray) {
        synchronized(this) {
            decoder?.let {
                it.feed(data)
                return
            }
            if (early.size < EARLY_MAX) early.add(data)
        }
    }

    override fun event(d: JsonObject) {
        if ((d["on"] as? JsonPrimitive)?.contentOrNull != "false") return
        // A lost link says so by itself, and the share starts again with it.
        onStopped(if (d.bool("lost")) null else LinkException(LinkError.OTHER))
    }

    fun attach(
        holder: SurfaceHolder,
        size: IntSize,
    ) {
        synchronized(this) {
            if (decoder != null) return
            val dec =
                ScreenDecoder(
                    holder.surface,
                    size.width,
                    size.height,
                    onBroken = { client.post("screen.sync", JsonObject(emptyMap())) },
                    onFailed = { onStopped(IllegalStateException("decoder")) },
                )
            early.forEach(dec::feed)
            early.clear()
            decoder = dec
        }
    }

    fun detach() {
        synchronized(this) {
            decoder?.close()
            decoder = null
            early.clear()
        }
    }

    companion object {
        private const val EARLY_MAX = 120
    }
}

@Composable
private fun ScreenView(
    unit: HeadUnit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val client = BridgeClient.get(context)
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val state by client.state.collectAsStateWithLifecycle()
    val connected = (state as? LinkState.Connected)?.unit?.fingerprint == unit.fingerprint
    var size by remember { mutableStateOf<IntSize?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var tries by remember { mutableIntStateOf(0) }
    val ended = stringResource(R.string.screen_ended)
    val noVideo = stringResource(R.string.screen_no_video)
    LaunchedEffect(unit.fingerprint) { owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { client.keep(unit) } }
    val session =
        remember(tries, connected) {
            ScreenSession(client) { why ->
                scope.launch {
                    size = null
                    error =
                        when (why) {
                            null -> null
                            is LinkException -> ended
                            else -> noVideo
                        }
                }
            }
        }
    // Shared while shown: started at each start of the screen, stopped when it leaves (or is hidden).
    LifecycleStartEffect(session) {
        error = null
        size = null
        if (connected) client.screenSink = session
        val job =
            scope.launch {
                if (!connected) return@launch
                attempt { client.call("screen.start", buildJsonObject { put("max", MAX_SIDE) }, timeoutMs = 30_000).obj() }
                    .onSuccess { o ->
                        size = IntSize(o.long("w").toInt(), o.long("h").toInt()).takeIf { it.width > 0 && it.height > 0 }
                        if (size == null) error = noVideo
                    }.onFailure { error = it.explain(context) }
            }
        onStopOrDispose {
            job.cancel()
            if (client.screenSink === session) {
                client.screenSink = null
                client.post("screen.stop", JsonObject(emptyMap()))
            }
            session.detach()
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding()) {
        val landscape = maxWidth > maxHeight
        val video: @Composable (Modifier) -> Unit = { m ->
            Box(m, contentAlignment = Alignment.Center) {
                val s = size
                val failed = (state as? LinkState.Failed)?.cause?.explain(context) ?: error
                val card = Modifier.padding(16.dp).widthIn(max = 480.dp)
                when {
                    failed != null ->
                        StatusCard(failed, Tone.ERROR, card) {
                            ActionButton(stringResource(R.string.retry), {
                                tries++
                                client.tryNow()
                            }, icon = Icons.Default.Refresh, emphasis = Emphasis.TEXT)
                        }
                    s == null || !connected -> StatusCard(stringResource(R.string.connecting, unit.name), Tone.BUSY, card)
                    else -> Video(s, session, client)
                }
            }
        }
        if (landscape) {
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                video(Modifier.weight(1f).fillMaxHeight())
                Keys(vertical = true, client, onClose)
            }
        } else {
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                video(Modifier.weight(1f).fillMaxWidth())
                Keys(vertical = false, client, onClose)
            }
        }
    }
}

/** The video, as large as the room allows at the head unit's proportions; each finger goes to the head unit. */
@SuppressLint("ClickableViewAccessibility")
@Composable
private fun Video(
    size: IntSize,
    session: ScreenSession,
    client: BridgeClient,
) {
    val name = stringResource(R.string.screen_title)
    DisposableEffect(session) { onDispose { session.detach() } }
    AndroidView(
        factory = { c ->
            SurfaceView(c).apply {
                holder.addCallback(
                    object : SurfaceHolder.Callback {
                        override fun surfaceCreated(holder: SurfaceHolder) = session.attach(holder, size)

                        override fun surfaceChanged(
                            holder: SurfaceHolder,
                            format: Int,
                            width: Int,
                            height: Int,
                        ) {}

                        override fun surfaceDestroyed(holder: SurfaceHolder) = session.detach()
                    },
                )
                setOnTouchListener { v, e ->
                    touch(client, e, v.width.toFloat(), v.height.toFloat())
                    true
                }
            }
        },
        modifier = Modifier.aspectRatio(size.width.toFloat() / size.height).semantics { contentDescription = name },
    )
}

/** Android's touches to `screen.touch`: `a` (d, m, u, c) and `f` (id, x, y of each finger, from 0 to 1). */
private fun touch(
    client: BridgeClient,
    e: MotionEvent,
    w: Float,
    h: Float,
) {
    if (w <= 0 || h <= 0) return
    fun finger(i: Int) = listOf(e.getPointerId(i).toFloat(), (e.getX(i) / w).coerceIn(0f, 1f), (e.getY(i) / h).coerceIn(0f, 1f))
    val (a, f) =
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> "d" to finger(e.actionIndex)
            MotionEvent.ACTION_MOVE -> "m" to (0 until e.pointerCount).flatMap { finger(it) }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> "u" to finger(e.actionIndex)
            MotionEvent.ACTION_CANCEL -> "c" to emptyList()
            else -> return
        }
    client.post(
        "screen.touch",
        buildJsonObject {
            put("a", a)
            put("f", JsonArray(f.map { JsonPrimitive(it) }))
        },
    )
}

/** Back, Home, recent apps of the head unit, and closing this screen: beside the video when the phone lies down. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Keys(
    vertical: Boolean,
    client: BridgeClient,
    onClose: () -> Unit,
) {
    fun key(code: Int) = client.post("screen.key", buildJsonObject { put("code", code) })
    val keys: @Composable () -> Unit = {
        IconKey(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.screen_back), { key(4) })
        IconKey(Icons.Default.Home, stringResource(R.string.screen_home), { key(3) })
        IconKey(Icons.Default.CropSquare, stringResource(R.string.screen_recents), { key(187) })
        IconKey(Icons.Default.Close, stringResource(R.string.screen_close), onClose, emphasis = Emphasis.TONAL)
    }
    if (vertical) {
        VerticalFloatingToolbar(expanded = true, Modifier.padding(8.dp)) { keys() }
    } else {
        HorizontalFloatingToolbar(expanded = true, Modifier.padding(8.dp)) { keys() }
    }
}

/** Largest side of the video asked for: the head unit's own screen (1280 × 720 or 1024 × 600). */
private const val MAX_SIDE = 1280
