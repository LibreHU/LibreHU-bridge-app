package org.librehu.bridge.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.librehu.bridge.protocol.BridgeRelay
import org.librehu.bridge.protocol.RelayHosts
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/**
 * This phone's Internet for the updates of the head unit's LibreHU apps ([BridgeRelay]), over the link in use, Wi-Fi or
 * Bluetooth: no hotspot to turn on. Only towards the servers of the updates ([RelayHosts]); what passes is HTTPS between
 * the head unit and them. The person turns it off in the tools of the head unit's screen.
 */
class InternetShare private constructor(
    context: Context,
) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("internet", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _on = MutableStateFlow(prefs.getBoolean("on", true))
    val on: StateFlow<Boolean> = _on.asStateFlow()

    private val _using = MutableStateFlow(false)

    /** The head unit downloads through this phone; still true for a moment after, between two files. */
    val using: StateFlow<Boolean> = _using.asStateFlow()
    private var users = 0
    private var idle: Job? = null
    private var relay: BridgeRelay? = null
    private var before = 0L

    /** Bytes passed since [using] is true. */
    val passed: Long get() = relay?.let { it.passed - before } ?: 0

    /** Opens a connection to a server of the updates; replaced by the tests. */
    @Volatile
    var dial: (host: String, port: Int) -> Socket = ::connect

    fun set(on: Boolean) {
        prefs.edit().putBoolean("on", on).apply()
        _on.value = on
        BridgeClient.get(app).shareInternet(on)
    }

    /** The relay of one link; [hold] keeps the link while it is used (1), then no longer (-1). */
    fun relay(
        send: (ByteArray) -> Unit,
        hold: (Int) -> Unit,
    ): BridgeRelay {
        lateinit var r: BridgeRelay
        r =
            BridgeRelay(send, ::open) { used ->
                hold(if (used) 1 else -1)
                used(r, used)
            }
        return r
    }

    @Synchronized
    private fun used(
        r: BridgeRelay,
        on: Boolean,
    ) {
        users += if (on) 1 else -1
        idle?.cancel()
        if (users > 0) {
            if (!_using.value || relay !== r) {
                relay = r
                before = r.passed
            }
            _using.value = true
        } else {
            idle =
                scope.launch {
                    delay(IDLE_MS)
                    _using.value = false
                    mobile.release()
                }
        }
    }

    private fun open(
        stream: BridgeRelay.Stream,
        target: String,
    ) {
        val host = target.substringBeforeLast(':')
        val port = target.substringAfterLast(':').toIntOrNull() ?: 0
        if (!RelayHosts.allowed(host, port)) {
            Log.w(TAG, "refused to the head unit: a server that is not one of the updates")
            stream.close("not allowed")
            return
        }
        Thread({
            try {
                dial(host, port).use { s ->
                    stream.accept()
                    stream.pump(s.getInputStream(), s.getOutputStream()) { s.close() }
                }
            } catch (e: Exception) {
                Log.i(TAG, "$host: ${e.message}")
                stream.close(e.message ?: e.javaClass.simpleName)
            }
        }, "bridge-relay-open").apply { isDaemon = true }.start()
    }

    private fun connect(
        host: String,
        port: Int,
    ): Socket {
        val net = network()
        var last: Exception? = null
        for (a in net.getAllByName(host)) {
            val s = net.socketFactory.createSocket()
            try {
                s.connect(InetSocketAddress(a, port), CONNECT_MS)
                s.tcpNoDelay = true
                return s
            } catch (e: Exception) {
                runCatching { s.close() }
                last = e
            }
        }
        throw last ?: IOException("$host not found")
    }

    /**
     * The phone's network in use when Android checked that it reaches the Internet; else the mobile data: on the head
     * unit's own Wi-Fi, the network in use leads to the head unit only.
     */
    private fun network(): Network {
        val cm = app.getSystemService(ConnectivityManager::class.java)
        val now = cm.activeNetwork
        if (now != null && cm.getNetworkCapabilities(now)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true) return now
        return mobile.get(cm)
    }

    /** Mobile data asked for while the phone is on a Wi-Fi without Internet, given back after the downloads. */
    private inner class Mobile {
        private var found: CompletableFuture<Network>? = null
        private var asked: ConnectivityManager.NetworkCallback? = null

        fun get(cm: ConnectivityManager): Network {
            val f = synchronized(this) { found ?: ask(cm) }
            return try {
                f.get(MOBILE_MS, TimeUnit.MILLISECONDS)
            } catch (_: Exception) {
                release()
                throw IOException("this phone has no Internet now")
            }
        }

        private fun ask(cm: ConnectivityManager): CompletableFuture<Network> {
            val f = CompletableFuture<Network>()
            val c =
                object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) {
                        f.complete(network)
                    }

                    override fun onLost(network: Network) = release()
                }
            cm.requestNetwork(
                NetworkRequest
                    .Builder()
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR)
                    .build(),
                c,
            )
            found = f
            asked = c
            return f
        }

        @Synchronized
        fun release() {
            found = null
            asked?.let { c -> runCatching { app.getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(c) } }
            asked = null
        }
    }

    private val mobile = Mobile()

    companion object {
        private const val TAG = "LibreHU-Bridge"
        private const val CONNECT_MS = 5_000

        /** Less than the time the head unit waits for a connection. */
        private const val MOBILE_MS = 8_000L
        private const val IDLE_MS = 5_000L

        @Volatile
        private var instance: InternetShare? = null

        fun get(context: Context): InternetShare = instance ?: synchronized(this) { instance ?: InternetShare(context).also { instance = it } }
    }
}
