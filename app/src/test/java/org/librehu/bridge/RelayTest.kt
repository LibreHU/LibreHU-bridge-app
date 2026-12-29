package org.librehu.bridge

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.librehu.bridge.data.BridgeClient
import org.librehu.bridge.data.InternetShare
import org.librehu.bridge.data.LinkState
import org.librehu.bridge.protocol.BridgeRelay
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

/** This phone's Internet for the head unit's updates. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RelayTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val open = ArrayList<AutoCloseable>()

    @Before fun fresh() {
        context.getSharedPreferences("internet", 0).edit().clear().commit()
        Reset.all()
    }

    @After fun end() = open.forEach { runCatching { it.close() } }

    private fun unit() = FakeUnit("Demo").also { open += it; Sample.fill(it) }

    private fun FakeUnit.offers() = calls.filter { it.first == "relay.offer" }.map { it.second["on"].toString() }

    private suspend fun until(what: String, ok: () -> Boolean) {
        repeat(100) { if (ok()) return; delay(50) }
        throw AssertionError(what)
    }

    private fun BridgeRelay.Stream.all() = ByteArrayOutputStream().also { o -> while (true) o.write(read() ?: break) }.toByteArray()

    @Test fun offered_whenTheSettingAllowsIt() = runBlocking {
        val u = unit()
        val c = BridgeClient.get(context)
        val share = InternetShare.get(context)
        c.connect(u.headUnit())
        until("offered") { u.offers() == listOf("true") }
        share.set(false)
        until("taken back") { u.offers() == listOf("true", "false") }
        val s = u.relays.last().open("github.com:443")
        assertFalse("a server is reached although the person refused", s.connected(700))
        share.set(true)
        until("offered again") { u.offers() == listOf("true", "false", "true") }
        assertTrue("still connected", c.state.value is LinkState.Connected)
    }

    @Test fun notOffered_whenThePersonRefused() = runBlocking {
        InternetShare.get(context).set(false)
        val u = unit()
        BridgeClient.get(context).connect(u.headUnit())
        delay(700)
        assertEquals(emptyList<String>(), u.offers())
        assertFalse("kept after a restart of the app", context.getSharedPreferences("internet", 0).getBoolean("on", true))
    }

    @Test fun olderService_keepsTheLink() = runBlocking {
        val u = unit().also { it.answers.remove("relay.offer") }
        val c = BridgeClient.get(context)
        c.connect(u.headUnit())
        until("offered") { u.offers() == listOf("true") }
        assertTrue(c.call("hello") is JsonObject)
        assertTrue("${c.state.value}", c.state.value is LinkState.Connected)
    }

    @Test fun headUnit_downloadsThroughThisPhone() = runBlocking {
        val body = ByteArray(2_000_000) { (it * 31).toByte() }
        val server = ServerSocket(0, 5, InetAddress.getByName("127.0.0.1")).also { open += it }
        thread(isDaemon = true) {
            runCatching {
                while (true) {
                    server.accept().use {
                        it.getInputStream().read()
                        it.getOutputStream().write(body)
                    }
                }
            }
        }
        val asked = ArrayList<String>()
        val share = InternetShare.get(context)
        share.dial = { host, port ->
            asked += "$host:$port"
            Socket(InetAddress.getByName("127.0.0.1"), server.localPort)
        }
        val u = unit()
        val c = BridgeClient.get(context)
        c.connect(u.headUnit())
        until("offered") { u.offers().isNotEmpty() }
        val s = u.relays.last().open("release-assets.githubusercontent.com:443")
        assertTrue("reached", s.connected(5_000))
        s.write(byteArrayOf(1))
        assertArrayEquals(body, s.all())
        assertEquals(listOf("release-assets.githubusercontent.com:443"), asked)
        assertTrue("the screen says so", share.using.value)
        assertEquals("bytes shown", body.size + 1L, share.passed)
        assertTrue("the rest of the link works", c.call("hello") is JsonObject)
        for (other in listOf("example.org:443", "github.com:22", "192.168.1.1:443")) {
            val no = u.relays.last().open(other)
            assertFalse(other, no.connected(2_000))
            assertEquals("not allowed", no.reason)
        }
        assertEquals("nothing else reached", 1, asked.size)
        until("over a moment after the last file") { !share.using.value.also { if (it) Thread.sleep(50) } }
    }
}
