package org.librehu.bridge

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.librehu.bridge.data.BridgeClient
import org.librehu.bridge.data.LinkState
import org.librehu.bridge.data.PairingCode
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.InetAddress
import java.net.ServerSocket

/** The link itself. Each test says what should happen: a failure is a bug of the app. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LinkTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val open = ArrayList<AutoCloseable>()

    @Before fun fresh() = Reset.all()

    @After fun end() = open.forEach { runCatching { it.close() } }

    private fun unit(name: String) = FakeUnit(name).also { open += it; Sample.fill(it) }

    @Test fun control_connectsAndCalls() = runBlocking {
        val u = unit("A")
        val c = BridgeClient.get(context)
        assertTrue(c.connect(u.headUnit()))
        assertTrue(c.call("hello") is JsonObject)
    }

    @Test fun pairing_unreachable_doesNotStayConnecting() = runBlocking {
        val port = ServerSocket(0).use { it.localPort }
        val c = BridgeClient.get(context)
        val e = runCatching { c.pair(PairingCode("x", ByteArray(24), "Demo", listOf("127.0.0.1"), port, null)) }.exceptionOrNull()
        assertNotNull("the pairing fails", e)
        assertFalse("state still ${c.state.value} after the failure", c.state.value is LinkState.Connecting)
    }

    @Test fun silentPeer_doesNotBlockTheNextConnection() = runBlocking {
        val mute = ServerSocket(0, 5, InetAddress.getByName("127.0.0.1")).also { open += it }
        val good = unit("B")
        val c = BridgeClient.get(context)
        val dead = good.headUnit().copy(fingerprint = "dead", port = mute.localPort)
        val first = CoroutineScope(Dispatchers.IO).async { c.connect(dead) }
        delay(500)
        val t = System.currentTimeMillis()
        val ok = withTimeoutOrNull(20_000) { c.connect(good.headUnit()) }
        println("silentPeer: second connection $ok after ${System.currentTimeMillis() - t} ms, first done ${first.isCompleted}")
        assertTrue("20 s later the good head unit is still not connected: ${c.state.value}", ok == true)
    }

    @Test fun noAnswer_isAReadableError() = runBlocking {
        val u = unit("A").also { it.answers["apps"] = { null } }
        val c = BridgeClient.get(context)
        c.connect(u.headUnit())
        val e = runCatching { c.call("apps", timeoutMs = 300) }.exceptionOrNull()
        println("noAnswer: ${e?.javaClass?.name}: ${e?.message}")
        assertFalse("${e?.javaClass?.simpleName} '${e?.message}' is a cancellation", e is CancellationException)
    }

    @Test fun linkLost_tellsTheSharedScreen() = runBlocking {
        val u = unit("A")
        val c = BridgeClient.get(context)
        c.connect(u.headUnit())
        val events = ArrayList<JsonObject>()
        c.screenSink = object : BridgeClient.ScreenSink {
            override fun frame(data: ByteArray) {}
            override fun event(d: JsonObject) { events += d }
        }
        u.drop()
        delay(1_500)
        println("linkLost: state ${c.state.value}, events $events")
        assertTrue("state ${c.state.value} but the shared screen heard nothing", events.isNotEmpty())
    }
}
