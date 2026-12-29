package org.librehu.bridge.data

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import org.librehu.bridge.protocol.BridgeChannel
import org.librehu.bridge.protocol.BridgeCrypto
import org.librehu.bridge.protocol.BridgeRelay
import java.io.Closeable
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.Socket
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

sealed class LinkState {
    data object Idle : LinkState()

    data class Connecting(
        val name: String,
        val fingerprint: String? = null,
    ) : LinkState()

    data class Connected(
        val unit: HeadUnit,
        /** Address on the Wi-Fi network; null over Bluetooth. */
        val address: String?,
    ) : LinkState()

    /** [fingerprint]: the head unit it was about, null for a first pairing. */
    data class Failed(
        val cause: LinkException,
        val fingerprint: String? = null,
    ) : LinkState()
}

/**
 * The link to one head unit (LibreHU-service's bridge): Wi-Fi first (every address known at once), Bluetooth next; the
 * encrypted [BridgeChannel], the phone's authentication, then requests and the `values` events.
 *
 * [keep] is what a screen uses: it connects, and connects again after a loss, as long as the screen is there.
 */
class BridgeClient private constructor(
    context: Context,
) {
    private val app = context.applicationContext
    private val units = Units.get(app)
    private val share = InternetShare.get(app)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow<LinkState>(LinkState.Idle)
    val state: StateFlow<LinkState> = _state.asStateFlow()

    /** Last `values` event (OBD, battery, car values…). */
    private val _values = MutableStateFlow<JsonObject?>(null)
    val values: StateFlow<JsonObject?> = _values.asStateFlow()

    /** Receives the shared screen's video frames and `screen` events ([org.librehu.bridge.ui.ScreenActivity]). */
    interface ScreenSink {
        fun frame(data: ByteArray)

        fun event(d: JsonObject)
    }

    /** Set while the head unit's screen is shown. A lost link is told with `{"on":false,"lost":true}`. */
    @Volatile
    var screenSink: ScreenSink? = null

    /**
     * Every request leaves from this one thread, in the order asked: a `screen.stop` then a `screen.start` reach the
     * head unit in that order, the touches too.
     */
    private val poster = Executors.newSingleThreadExecutor()

    /** One connection attempt at a time. */
    private val lock = Mutex()

    /** The attempt under way: closed when another head unit is asked for, it would hold [lock] for seconds. */
    @Volatile
    private var attempt: Attempt? = null

    /** The link in use. */
    @Volatile
    private var link: Link? = null
    private val ids = AtomicInteger(1)
    private val again = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private var holders = 0
    private var release: Job? = null

    private class Transport(
        val input: InputStream,
        val output: OutputStream,
        val close: Closeable,
        val address: String?,
    )

    /** What a connection attempt opened so far: [abort] makes its blocked reads and connects fail at once. */
    private class Attempt(
        val fingerprint: String?,
    ) {
        private val opened = CopyOnWriteArrayList<Closeable>()

        @Volatile
        var aborted = false
            private set

        fun <T : Closeable> track(c: T): T {
            opened += c
            if (aborted) runCatching { c.close() }
            return c
        }

        /** [kept] is the socket of the link that came out of it. */
        fun closeOthers(kept: Closeable?) = opened.forEach { if (it !== kept) runCatching { it.close() } }

        fun abort() {
            aborted = true
            closeOthers(null)
        }
    }

    private inner class Link(
        val channel: BridgeChannel,
        val transport: Transport,
        val unit: HeadUnit,
    ) {
        val pending = ConcurrentHashMap<Int, CompletableDeferred<JsonObject>>()

        @Volatile
        var heardAt = SystemClock.elapsedRealtime()
        var watchdog: Job? = null

        /** This phone's Internet for the head unit's updates; null while it is not offered. */
        @Volatile
        var relay: BridgeRelay? = null

        fun silentMs() = SystemClock.elapsedRealtime() - heardAt

        fun end(cause: LinkException) {
            runCatching { transport.close.close() }
            watchdog?.cancel()
            pending.values.forEach { it.completeExceptionally(cause) }
            pending.clear()
            relay?.close()
        }
    }

    // --- Pairing and connection -----------------------------------------------------------------------------------

    /** Pairs with the head unit of a scanned QR code. */
    suspend fun pair(code: PairingCode): HeadUnit =
        establish(code.name, null) { a ->
            val (ch, t) =
                reach(a, code.ips, code.port, code.bluetooth, code.fingerprint) {
                    put("mode", "qr")
                    put("name", phoneName())
                    put("proof", BridgeCrypto.b64(BridgeCrypto.hmac(code.token, it.transcript)))
                }
            paired(ch, t, code.fingerprint, code.ips, code.port, code.bluetooth, ANSWER_TIMEOUT_MS)
        }.unit

    /** Pairs over Bluetooth with a head unit already paired with this phone: confirmed on the head unit. */
    @SuppressLint("MissingPermission")
    suspend fun pair(device: BluetoothDevice): HeadUnit =
        establish(device.name ?: device.address, null) { a ->
            val t = bluetooth(a, device.address)
            val ch = handshake(t, null) { put("mode", "bt"); put("name", phoneName()) }
            paired(ch, t, ch.serverFingerprint, emptyList(), DEFAULT_PORT, device.address, CONFIRM_TIMEOUT_MS)
        }.unit

    private suspend fun paired(
        ch: BridgeChannel,
        t: Transport,
        fingerprint: String,
        ips: List<String>,
        port: Int,
        bt: String?,
        timeoutMs: Long,
    ): Link {
        val r = answer(ch, t, timeoutMs)
        val id = r.str("id") ?: throw LinkException(LinkError.OLD_SERVICE, "no id")
        val credential = r.str("credential") ?: throw LinkException(LinkError.OLD_SERVICE, "no credential")
        val unit = HeadUnit(fingerprint, r.str("unit") ?: "LibreHU", id, credential, ips, port, bt)
        units.save(unit)
        return Link(ch, t, unit)
    }

    /** Connects to a paired head unit (nothing when already connected to it); the reason of a failure is in [state]. */
    suspend fun connect(unit: HeadUnit): Boolean {
        link?.let { if (it.unit.fingerprint == unit.fingerprint) return true }
        return try {
            establish(unit.name, unit.fingerprint) { a ->
                if (unit.credential.isEmpty()) throw LinkException(LinkError.PAIR_AGAIN)
                val (ch, t) =
                    reach(a, unit.ips, unit.port, unit.bluetooth, unit.fingerprint) {
                        put("mode", "cred")
                        put("id", unit.deviceId)
                        put("name", phoneName())
                        put("proof", BridgeCrypto.b64(BridgeCrypto.hmac(BridgeCrypto.unb64(unit.credential), it.transcript)))
                    }
                val r = answer(ch, t, ANSWER_TIMEOUT_MS)
                t.address?.let { units.seenAt(unit.fingerprint, it) }
                Link(ch, t, unit.copy(name = r.str("unit") ?: unit.name))
            }
            true
        } catch (_: LinkException) {
            false
        }
    }

    /**
     * Keeps a link to [unit] until the caller's coroutine ends: connects, and after a loss connects again with growing
     * waits ([tryNow] skips one). Only an error that pairing again would solve stops the tries. With [steal] false, a
     * link another screen has with another head unit is left alone.
     */
    suspend fun keep(
        unit: HeadUnit,
        steal: Boolean = true,
    ) = withContext(Dispatchers.IO) {
        hold(1)
        try {
            var tries = 0
            while (isActive) {
                if (!steal) state.first { it !is LinkState.Connected && it !is LinkState.Connecting || it.about(unit) }
                if (connect(unit)) {
                    val since = SystemClock.elapsedRealtime()
                    state.first { it !is LinkState.Connected || it.unit.fingerprint != unit.fingerprint }
                    if (SystemClock.elapsedRealtime() - since > STABLE_MS) tries = 0
                }
                val failed = state.value as? LinkState.Failed
                if (failed?.cause?.error?.final == true) again.first() else withTimeoutOrNull(WAITS_MS[tries]) { again.first() }
                tries = (tries + 1).coerceAtMost(WAITS_MS.lastIndex)
            }
        } finally {
            hold(-1)
        }
    }

    private fun LinkState.about(unit: HeadUnit) =
        when (this) {
            is LinkState.Connected -> this.unit.fingerprint == unit.fingerprint
            is LinkState.Connecting -> fingerprint == unit.fingerprint
            else -> true
        }

    /** The next try of [keep], at once. */
    fun tryNow() {
        again.tryEmit(Unit)
    }

    /** Keeps the link open while [block] runs, screen or not (a file being copied). */
    suspend fun <T> holding(block: suspend () -> T): T {
        hold(1)
        try {
            return block()
        } finally {
            hold(-1)
        }
    }

    /** No screen needs the link any more: closed after a while (the head unit sends its values every second). */
    @Synchronized
    private fun hold(d: Int) {
        holders += d
        release?.cancel()
        release =
            if (holders > 0) {
                null
            } else {
                scope.launch {
                    delay(RELEASE_MS)
                    disconnect()
                }
            }
    }

    /**
     * One attempt, alone: an attempt under way for another head unit is dropped, the link in use is closed, then [body]
     * opens the new one. Whatever happens, the sockets not kept are closed and [state] says how it ended.
     */
    private suspend fun establish(
        name: String,
        fingerprint: String?,
        body: suspend (Attempt) -> Link,
    ): Link {
        attempt?.let { if (fingerprint == null || it.fingerprint != fingerprint) it.abort() }
        return withContext(Dispatchers.IO) {
            lock.withLock {
                link?.let { if (it.unit.fingerprint == fingerprint) return@withLock it }
                disconnect()
                val a = Attempt(fingerprint)
                attempt = a
                _state.value = LinkState.Connecting(name, fingerprint)
                var made: Link? = null
                try {
                    made = abortable(a) { body(a) }
                    started(made)
                    made
                } catch (e: Exception) {
                    val cause = cause(e)
                    Log.i(TAG, "connection: ${cause.error} ${e.message}")
                    // Dropped for another head unit, or the screen left: not a failure to show.
                    _state.value = if (a.aborted || e is CancellationException) LinkState.Idle else LinkState.Failed(cause, fingerprint)
                    throw if (e is CancellationException) e else cause
                } finally {
                    a.closeOthers(made?.transport?.close)
                    attempt = null
                }
            }
        }
    }

    /** Runs [body], whose blocked reads fail as soon as the caller is cancelled. */
    private suspend fun <T> abortable(
        a: Attempt,
        body: suspend () -> T,
    ): T =
        coroutineScope {
            val done = AtomicBoolean()
            val watch =
                launch(start = CoroutineStart.UNDISPATCHED) {
                    try {
                        awaitCancellation()
                    } finally {
                        if (!done.get()) a.abort()
                    }
                }
            try {
                body()
            } finally {
                if (currentCoroutineContext().isActive) done.set(true)
                watch.cancel()
            }
        }

    /** Runs the blocking [body]; past [timeoutMs], [c] is closed and it fails with [LinkError.NO_ANSWER]. */
    private suspend fun <T> within(
        c: Closeable,
        timeoutMs: Long,
        body: () -> T,
    ): T {
        val late = AtomicBoolean()
        val timer =
            scope.launch {
                delay(timeoutMs)
                late.set(true)
                runCatching { c.close() }
            }
        try {
            return body()
        } catch (e: Exception) {
            throw if (late.get()) LinkException(LinkError.NO_ANSWER, "nothing after $timeoutMs ms") else e
        } finally {
            timer.cancel()
        }
    }

    /**
     * Opens and authenticates the first way that leads to the head unit [pinned]. An address that answers but is mute or
     * another device (the network gave it to someone else) is set aside and the next one tried, Bluetooth last.
     */
    private suspend fun reach(
        a: Attempt,
        ips: List<String>,
        port: Int,
        bt: String?,
        pinned: String,
        auth: JsonObjectBuilder.(BridgeChannel) -> Unit,
    ): Pair<BridgeChannel, Transport> {
        val left = (ips + gateways()).distinct().toMutableList()
        var first: Exception? = null
        while (true) {
            val t =
                try {
                    tcp(a, left, port) ?: bluetooth(a, bt ?: throw LinkException(LinkError.UNREACHABLE))
                } catch (e: LinkException) {
                    throw first ?: LinkException(LinkError.UNREACHABLE, e.message)
                }
            try {
                return handshake(t, pinned, auth) to t
            } catch (e: Exception) {
                runCatching { t.close.close() }
                if (a.aborted || t.address == null) throw first ?: e
                if (first == null) first = e
                left -= t.address
            }
        }
    }

    private suspend fun handshake(
        t: Transport,
        pinned: String?,
        auth: JsonObjectBuilder.(BridgeChannel) -> Unit,
    ): BridgeChannel =
        within(t.close, HANDSHAKE_TIMEOUT_MS) {
            BridgeChannel.connect(t.input, t.output, pinned).also { ch -> ch.send(buildJsonObject { auth(ch) }) }
        }

    /** The head unit's answer to the authentication: over Bluetooth it waits for its user. */
    private suspend fun answer(
        ch: BridgeChannel,
        t: Transport,
        timeoutMs: Long,
    ): JsonObject {
        val r = within(t.close, timeoutMs) { ch.receive() }
        if ((r["ok"] as? JsonPrimitive)?.booleanOrNull != true) throw LinkException(LinkError.of(r.str("e") ?: "refused"), r.str("e"))
        return r
    }

    private fun cause(e: Exception): LinkException {
        if (e is LinkException) return e
        val known = LinkError.of(e.message)
        return LinkException(if (known == LinkError.OTHER || known == LinkError.FAILED) LinkError.LOST else known, e.message)
    }

    // --- Requests ------------------------------------------------------------------------------------------------

    /**
     * One request; throws [LinkException] with the kind of error. A head unit that could not do it answers `false`
     * (launch, reboot, files, Android settings): an error too, never a success.
     */
    suspend fun call(
        method: String,
        params: JsonObject = JsonObject(emptyMap()),
        timeoutMs: Long = CALL_TIMEOUT_MS,
    ): JsonElement {
        val l = link ?: throw LinkException(LinkError.NOT_CONNECTED)
        val id = ids.getAndIncrement()
        val answer = CompletableDeferred<JsonObject>()
        l.pending[id] = answer
        val asked = SystemClock.elapsedRealtime()
        try {
            // The send has its own thread, so that the time limit covers it too (a full socket buffer blocks it).
            poster.execute {
                if (answer.isActive) {
                    try {
                        l.channel.send(
                            buildJsonObject {
                                put("id", id)
                                put("m", method)
                                put("p", params)
                            },
                        )
                    } catch (_: Exception) {
                        answer.completeExceptionally(LinkException(LinkError.LOST))
                    }
                }
            }
            if (link !== l) throw LinkException(LinkError.LOST)
            val r = withTimeoutOrNull(timeoutMs) { answer.await() }
            if (r == null) {
                val silent = SystemClock.elapsedRealtime() - maxOf(asked, l.heardAt)
                if (silent > SILENCE_MS) lost(l, LinkException(LinkError.LOST, "nothing heard for $silent ms"))
                throw LinkException(LinkError.NO_ANSWER, "$method: no answer")
            }
            r["e"]?.let {
                val m = (it as? JsonPrimitive)?.contentOrNull
                throw LinkException(LinkError.of(m), m)
            }
            val result = r["r"] ?: JsonPrimitive(true)
            if ((result as? JsonPrimitive)?.booleanOrNull == false) throw LinkException(LinkError.FAILED, "$method: false")
            return result
        } finally {
            l.pending.remove(id)
            answer.cancel()
        }
    }

    /** A request the head unit does not answer (`screen.touch`…); dropped when not connected. */
    fun post(
        method: String,
        params: JsonObject,
    ) {
        val l = link ?: return
        poster.execute {
            runCatching {
                l.channel.send(
                    buildJsonObject {
                        put("m", method)
                        put("p", params)
                    },
                )
            }
        }
    }

    /** Forgets [unit], on the head unit too when connected to it; true when the head unit was told. */
    suspend fun forget(unit: HeadUnit): Boolean {
        val told = link?.unit?.fingerprint == unit.fingerprint && runCatching { call("forget", timeoutMs = 5_000) }.isSuccess
        if (link?.unit?.fingerprint == unit.fingerprint) disconnect()
        units.remove(unit.fingerprint)
        return told
    }

    fun disconnect() {
        val l = take(null)
        l?.end(LinkException(LinkError.NOT_CONNECTED))
        if (_state.value !is LinkState.Connecting) _state.value = LinkState.Idle
        if (l != null) screenSink?.event(SCREEN_LOST)
    }

    /** Takes the link out of use, once: [only] when given, whatever it is otherwise. */
    @Synchronized
    private fun take(only: Link?): Link? {
        val l = link ?: return null
        if (only != null && l !== only) return null
        link = null
        _values.value = null
        return l
    }

    private fun lost(
        l: Link,
        cause: LinkException,
    ) {
        if (take(l) == null) return
        Log.i(TAG, "link closed: ${cause.message}")
        l.end(cause)
        _state.value = LinkState.Failed(cause, l.unit.fingerprint)
        screenSink?.event(SCREEN_LOST)
    }

    private fun started(l: Link) {
        link = l
        _state.value = LinkState.Connected(l.unit, l.transport.address)
        Thread({ readLoop(l) }, "bridge-read").apply { isDaemon = true }.start()
        l.watchdog = scope.launch { watch(l) }
        poster.execute {
            runCatching {
                l.channel.send(
                    buildJsonObject {
                        put("id", 0)
                        put("m", "subscribe")
                    },
                )
            }
        }
        if (share.on.value) offer(l, true)
    }

    /** Offers this phone's Internet to the head unit in use, or takes it back ([InternetShare]). */
    fun shareInternet(on: Boolean) {
        link?.let { offer(it, on) }
    }

    /** A LibreHU-service that does not know it answers with an error, which nobody waits for. */
    @Synchronized
    private fun offer(
        l: Link,
        on: Boolean,
    ) {
        if (on == (l.relay != null)) return
        if (on) {
            l.relay = share.relay(l.channel::sendBinary, ::hold)
        } else {
            l.relay?.close()
            l.relay = null
        }
        poster.execute {
            runCatching {
                l.channel.send(
                    buildJsonObject {
                        put("id", 0)
                        put("m", "relay.offer")
                        put("p", buildJsonObject { put("on", on) })
                    },
                )
            }
        }
    }

    /** The head unit sends its values every second: silent, it is asked once, then the link is taken as lost. */
    private suspend fun watch(l: Link) {
        while (true) {
            delay(WATCH_MS)
            if (l.silentMs() < SILENCE_MS || l.pending.isNotEmpty()) continue
            val before = l.heardAt
            val ok = runCatching { call("hello", timeoutMs = PING_MS) }.isSuccess
            if (!ok && l.heardAt == before) lost(l, LinkException(LinkError.LOST, "silent"))
        }
    }

    private fun readLoop(l: Link) {
        try {
            while (link === l) {
                val f = l.channel.receiveAny()
                l.heardAt = SystemClock.elapsedRealtime()
                if (f is ByteArray) {
                    if (BridgeRelay.isRelay(f)) l.relay?.receive(f) else screenSink?.frame(f)
                    continue
                }
                val m = f as JsonObject
                if (m["ev"] != null) {
                    when (m.str("ev")) {
                        "values" -> if (link === l) _values.value = m["d"] as? JsonObject
                        "screen" -> (m["d"] as? JsonObject)?.let { screenSink?.event(it) }
                    }
                    continue
                }
                val id = (m["id"] as? JsonPrimitive)?.intOrNull ?: continue
                l.pending[id]?.complete(m)
            }
        } catch (e: Exception) {
            lost(l, LinkException(LinkError.LOST, e.message))
        } finally {
            runCatching { l.transport.close.close() }
        }
    }

    // --- Transports ----------------------------------------------------------------------------------------------

    /** Every address tried at once, a short head start for the first ones: the first to answer is kept. */
    private suspend fun tcp(
        a: Attempt,
        ips: List<String>,
        port: Int,
    ): Transport? =
        coroutineScope {
            val first = CompletableDeferred<Transport?>()
            val tries =
                ips.mapIndexed { i, ip ->
                    launch(Dispatchers.IO) {
                        delay(i * TCP_STAGGER_MS)
                        val s = a.track(Socket())
                        try {
                            s.connect(InetSocketAddress(ip, port), TCP_TIMEOUT_MS)
                            s.tcpNoDelay = true
                            if (first.complete(Transport(s.getInputStream(), s.getOutputStream(), s, ip))) return@launch
                        } catch (_: Exception) {
                        }
                        runCatching { s.close() }
                    }
                }
            launch {
                tries.forEach { it.join() }
                first.complete(null)
            }
            first.await().also { won ->
                if (won != null) {
                    tries.forEach { it.cancel() }
                    a.closeOthers(won.close)
                }
            }
        }

    /** The router of the phone's Wi-Fi: the head unit itself when the phone is on its hotspot. */
    private fun gateways(): List<String> =
        runCatching {
            val cm = app.getSystemService(ConnectivityManager::class.java)
            cm.allNetworks
                .filter { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true }
                .flatMap { cm.getLinkProperties(it)?.routes.orEmpty() }
                .filter { it.isDefaultRoute }
                .mapNotNull { (it.gateway as? Inet4Address)?.takeIf { g -> !g.isAnyLocalAddress }?.hostAddress }
        }.getOrDefault(emptyList())

    @SuppressLint("MissingPermission")
    private suspend fun bluetooth(
        a: Attempt,
        address: String,
    ): Transport =
        try {
            val adapter = BluetoothAdapter.getDefaultAdapter()
            if (adapter == null || !adapter.isEnabled) throw LinkException(LinkError.BLUETOOTH_OFF)
            val s = a.track(adapter.getRemoteDevice(address).createRfcommSocketToServiceRecord(UUID_RFCOMM))
            // Refused without BLUETOOTH_SCAN on Android 12 and later: only a help.
            runCatching { adapter.cancelDiscovery() }
            within(s, BLUETOOTH_TIMEOUT_MS) { s.connect() }
            Transport(s.inputStream, s.outputStream, s, null)
        } catch (e: LinkException) {
            throw e
        } catch (e: Exception) {
            if (a.aborted || e is CancellationException) throw e
            Log.i(TAG, "bluetooth: ${e.message}")
            throw LinkException(LinkError.BLUETOOTH, e.message)
        }

    private fun phoneName(): String = listOfNotNull(Build.MANUFACTURER, Build.MODEL).joinToString(" ").take(64)

    private fun JsonObject.str(k: String): String? = (this[k] as? JsonPrimitive)?.contentOrNull

    companion object {
        private const val TAG = "LibreHU-Bridge"
        const val DEFAULT_PORT = 47800
        private const val TCP_TIMEOUT_MS = 2_500
        private const val TCP_STAGGER_MS = 200L
        private const val BLUETOOTH_TIMEOUT_MS = 15_000L
        private const val HANDSHAKE_TIMEOUT_MS = 6_000L
        private const val ANSWER_TIMEOUT_MS = 8_000L

        /** The head unit gives its user a minute to confirm. */
        private const val CONFIRM_TIMEOUT_MS = 70_000L
        private const val CALL_TIMEOUT_MS = 15_000L
        private const val SILENCE_MS = 8_000L
        private const val WATCH_MS = 4_000L
        private const val PING_MS = 4_000L

        /** Waits between the tries of [keep]; back to the first after a link that held [STABLE_MS]. */
        private val WAITS_MS = longArrayOf(1_000, 2_000, 5_000, 10_000, 20_000)
        private const val STABLE_MS = 10_000L
        private const val RELEASE_MS = 30_000L
        private val SCREEN_LOST = buildJsonObject { put("on", false); put("lost", true) }
        val UUID_RFCOMM: UUID = UUID.fromString("6c1b2e6a-8f0e-4b8c-9a51-1ebd2d4c0b01")

        @Volatile
        private var instance: BridgeClient? = null

        fun get(context: Context): BridgeClient = instance ?: synchronized(this) { instance ?: BridgeClient(context).also { instance = it } }
    }
}
