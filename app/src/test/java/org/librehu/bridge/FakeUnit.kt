package org.librehu.bridge

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.security.keystore.KeyGenParameterSpec
import android.util.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import org.librehu.bridge.data.HeadUnit
import org.librehu.bridge.protocol.BridgeChannel
import org.librehu.bridge.protocol.BridgeCrypto
import org.librehu.bridge.protocol.BridgeRelay
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.Key
import java.security.KeyStoreSpi
import java.security.Provider
import java.security.SecureRandom
import java.security.Security
import java.security.cert.Certificate
import java.security.spec.AlgorithmParameterSpec
import java.util.Collections
import java.util.Date
import java.util.Enumeration
import java.util.concurrent.CopyOnWriteArrayList
import javax.crypto.KeyGeneratorSpi
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

/** Refusal of the head unit (`{"e": …}`). */
class Refused(message: String) : Exception(message)

/** A head unit on 127.0.0.1 that speaks the real protocol ([BridgeChannel.accept]); [answers] by method. */
class FakeUnit(val name: String, private val authDelayMs: Long = 0) : AutoCloseable {
    private val keys = BridgeCrypto.newKeyPair()
    private val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
    private val sockets = CopyOnWriteArrayList<Socket>()
    val channels = CopyOnWriteArrayList<BridgeChannel>()

    /** The head unit's end of the phone's Internet, one per link. */
    val relays = CopyOnWriteArrayList<BridgeRelay>()

    /** `method` or `method:param` in the order received. */
    val calls = CopyOnWriteArrayList<Pair<String, JsonObject>>()
    val answers = HashMap<String, (JsonObject) -> JsonElement?>()

    @Volatile var values: JsonObject? = null

    @Volatile var accepted = 0

    init {
        answers["subscribe"] = { JsonPrimitive(true) }
        answers["gps.watch"] = { JsonPrimitive(true) }
        answers["relay.offer"] = { JsonPrimitive(true) }
        thread("accept") {
            while (true) {
                val s = server.accept()
                accepted++
                sockets += s
                thread("unit") { runCatching { serve(s) }; runCatching { s.close() }; sockets -= s }
            }
        }
    }

    private fun thread(n: String, body: () -> Unit) = Thread({ runCatching(body) }, "$name-$n").apply { isDaemon = true }.start()

    private fun serve(s: Socket) {
        val ch = BridgeChannel.accept(s.getInputStream(), s.getOutputStream(), keys)
        ch.receive()
        if (authDelayMs > 0) Thread.sleep(authDelayMs)
        ch.send(buildJsonObject { put("ok", true); put("unit", name); put("id", "phone1"); put("credential", BridgeCrypto.b64(ByteArray(32) { 7 })) })
        channels += ch
        val relay = BridgeRelay(ch::sendBinary).also { relays += it }
        while (true) {
            val f = ch.receiveAny()
            if (f is ByteArray) {
                relay.receive(f)
                continue
            }
            val r = f as JsonObject
            val m = (r["m"] as JsonPrimitive).content
            val p = r["p"] as? JsonObject ?: JsonObject(emptyMap())
            calls += m to p
            if (m == "subscribe") values?.let { v -> ch.send(buildJsonObject { put("ev", "values"); put("d", v) }) }
            val id = r["id"] ?: continue
            val out =
                try {
                    val a = answers[m] ?: throw Refused("unknown method $m")
                    val v = a(p) ?: continue
                    buildJsonObject { put("id", id); put("r", v) }
                } catch (e: Refused) {
                    buildJsonObject { put("id", id); put("e", e.message) }
                }
            ch.send(out)
        }
    }

    fun headUnit() = HeadUnit(BridgeCrypto.fingerprint(keys.public), name, "phone1", BridgeCrypto.b64(ByteArray(32) { 7 }), listOf("127.0.0.1"), server.localPort, null)

    fun count(method: String) = calls.count { it.first == method }

    val open get() = sockets.count { !it.isClosed }

    /** The link drops (Wi-Fi lost, unit asleep) but the head unit is still there. */
    fun drop() = sockets.forEach { runCatching { it.close() } }

    override fun close() {
        runCatching { server.close() }
        drop()
    }
}

/** The Android keystore, in memory (Robolectric has none). */
object FakeKeyStore {
    val keys = HashMap<String, SecretKey>()

    fun install() {
        if (Security.getProvider("AndroidKeyStore") == null) Security.addProvider(Prov())
    }

    class Prov : Provider("AndroidKeyStore", 1.0, "test") {
        init {
            put("KeyStore.AndroidKeyStore", Ks::class.java.name)
            put("KeyGenerator.AES", Gen::class.java.name)
        }
    }

    class Gen : KeyGeneratorSpi() {
        private var alias = ""
        override fun engineInit(r: SecureRandom?) {}
        override fun engineInit(s: AlgorithmParameterSpec, r: SecureRandom?) { alias = (s as KeyGenParameterSpec).keystoreAlias }
        override fun engineInit(n: Int, r: SecureRandom?) {}
        override fun engineGenerateKey(): SecretKey = SecretKeySpec(ByteArray(32).also { SecureRandom().nextBytes(it) }, "AES").also { keys[alias] = it }
    }

    class Ks : KeyStoreSpi() {
        override fun engineGetKey(a: String, p: CharArray?): Key? = keys[a]
        override fun engineGetCertificateChain(a: String?): Array<Certificate>? = null
        override fun engineGetCertificate(a: String?): Certificate? = null
        override fun engineGetCreationDate(a: String?): Date = Date()
        override fun engineSetKeyEntry(a: String?, k: Key?, p: CharArray?, c: Array<out Certificate>?) {}
        override fun engineSetKeyEntry(a: String?, k: ByteArray?, c: Array<out Certificate>?) {}
        override fun engineSetCertificateEntry(a: String?, c: Certificate?) {}
        override fun engineDeleteEntry(a: String?) {}
        override fun engineAliases(): Enumeration<String> = Collections.enumeration(keys.keys)
        override fun engineContainsAlias(a: String?) = a in keys
        override fun engineSize() = keys.size
        override fun engineIsKeyEntry(a: String?) = true
        override fun engineIsCertificateEntry(a: String?) = false
        override fun engineGetCertificateAlias(c: Certificate?): String? = null
        override fun engineStore(o: OutputStream?, p: CharArray?) {}
        override fun engineLoad(i: InputStream?, p: CharArray?) {}
    }
}

/** What a UJC201 / JCAC10003 with LibreHU-service would answer (made-up values, no real unit). */
object Sample {
    private fun j(s: String) = Json.parseToJsonElement(s)

    private fun icon(colour: Int, letter: String): String {
        val b = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawRoundRect(4f, 4f, 92f, 92f, 24f, 24f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colour })
        c.drawText(letter, 32f, 66f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = -1; textSize = 48f })
        return Base64.encodeToString(ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray(), Base64.NO_WRAP)
    }

    fun hello(name: String, root: Boolean = true) =
        j("""{"unit":"$name","api":14,"bridge":2,"features":["apps","reboot","system","gps","files","logs","settings","screen","relay"],"root":$root,"rootFiles":false}""")

    val values =
        j(
            """{"battery":{"voltage":12.4,"percent":64,"status":"DISCHARGING"},
            "gps":{"enabled":true,"fix":true,"visible":23,"used":11,"cn0":31,"accuracyM":4,"speedKmh":52,"altitudeM":118,"firstFixMs":23400,
              "constellations":[{"name":"GPS","used":6,"visible":10},{"name":"GLONASS","used":3,"visible":7},{"name":"Galileo","used":2,"visible":4},{"name":"BeiDou","used":0,"visible":2}],
              "sats":[${(0 until 23).joinToString(",") { """{"cn0":${12 + (it * 7) % 34},"used":${it % 2 == 0}}""" }}]},
            "system":{"temps":[{"name":"mtktscpu","c":66.0},{"name":"mtktspmic","c":48.0},{"name":"mtktsbattery","c":39.0}],"cpuMhz":["1500","1500","1500","1500"],"load":[2.1,1.8,1.7],"uptimeS":18420,
              "memTotal":2097152000,"memFree":734003200,"data":{"total":25769803776,"free":13958643712}},
            "obd":{"SPEED":"52","RPM":"1850","COOLANT_TEMP":"88","FUEL_LEVEL":"41"}}""",
        ) as JsonObject

    val pages =
        j(
            """[{"id":"org.librehu.service:audio","title":"Son","icon":"volume"},{"id":"org.librehu.service:display","title":"Écran","icon":"display"},
            {"id":"org.librehu.service:lights","title":"Éclairage","icon":"light"},{"id":"org.librehu.service:camera","title":"Caméra de recul","icon":"camera"},
            {"id":"org.librehu.fm:main","title":"Radio","icon":"radio"},{"id":"org.librehu.launcher:main","title":"Accueil","icon":"home"}]""",
        )

    val audio =
        j(
            """{"items":[{"type":"section","id":"s","label":"Volume"},{"type":"slider","id":"volume","label":"Volume","min":0,"max":40,"value":18},
            {"type":"switch","id":"speedvol","label":"Volume selon la vitesse","value":true,"hint":"Monte un peu le son quand la voiture roule vite."},
            {"type":"choice","id":"source","label":"Source au démarrage","value":"last","options":[{"v":"last","l":"Dernière"},{"v":"fm","l":"Radio FM"},{"v":"bt","l":"Bluetooth"},{"v":"aux","l":"AUX"},{"v":"usb","l":"USB"},{"v":"aa","l":"Android Auto"},{"v":"none","l":"Aucune"}]},
            {"type":"section","id":"s2","label":"Égaliseur"},{"type":"slider","id":"bu_peq_f0","label":"Bande 1 · Fréquence","min":20,"max":20000,"value":120,"display":"120 Hz"},
            {"type":"text","id":"nm","label":"Nom du préréglage","value":"Demo"},{"type":"button","id":"reset","label":"Remettre à zéro","confirm":true,"hint":"Tous les réglages du son reviennent à leur valeur d'origine."}]}""",
        )

    /** The page of LibreHU Apps while it downloads through the phone. */
    val updates =
        j(
            """{"refresh":1500,"items":[{"type":"info","id":"state","label":"Vérification… · Internet du téléphone (Demo)","value":"","progress":-1},
            {"type":"button","id":"check","label":"Vérifier maintenant"},
            {"type":"info","id":"v_1","label":"LibreHU-service","value":"Téléchargement… 6,2 / 14,8 Mo · 1,1 Mo/s · 8 s","progress":0.42},
            {"type":"info","id":"v_2","label":"LibreHU Launcher","value":"En attente…","progress":0},
            {"type":"info","id":"v_3","label":"LibreHU FM","value":"2.4.0-main-beta"}]}""",
        )

    val apps by lazy {
        val a = listOf("Radio FM" to 0xFF1A73E8, "Launcher" to 0xFF188038, "Téléphone" to 0xFFB3261E, "Android Auto" to 0xFF6750A4, "CarPlay" to 0xFF202124, "ViPER4Android" to 0xFFB45309, "LibreHU Apps" to 0xFF12858F, "Dashcam" to 0xFF5F6368)
        j("[" + a.joinToString(",") { (n, c) -> """{"pkg":"org.${n.lowercase().filter { it.isLetter() }}","label":"$n","system":false,"icon":"${icon(c.toInt(), n.take(1))}"}""" } + "]")
    }

    val roots = j("""[{"path":"/sdcard","kind":"internal"},{"path":"/storage/1A2B-3C4D","kind":"removable"}]""")

    val files =
        j(
            """[{"name":"Music","dir":true,"size":0,"mtime":1766000000},{"name":"Download","dir":true,"size":0,"mtime":1766100000},{"name":"LibreHU","dir":true,"size":0,"mtime":1766200000},
            {"name":"photo.jpg","dir":false,"size":2400000,"mtime":1766300000},{"name":"LibreHU-lineage-17.1-ujc201-signed-20261220.zip","dir":false,"size":912000000,"mtime":1766300000}]""",
        )

    fun fill(u: FakeUnit, root: Boolean = true) {
        u.values = values
        u.answers["hello"] = { hello(u.name, root) }
        u.answers["pages"] = { pages }
        u.answers["page"] = { audio }
        u.answers["apps"] = { apps }
        u.answers["fs.roots"] = { roots }
        u.answers["fs.list"] = { files }
        u.answers["launch"] = { JsonPrimitive(true) }
        u.answers["reboot"] = { JsonPrimitive(true) }
        u.answers["key"] = { JsonPrimitive(true) }
        for (m in listOf("fs.write", "fs.rename", "fs.mkdir", "fs.delete", "settings.put", "settings.delete")) u.answers[m] = { JsonPrimitive(true) }
        u.answers["forget"] = { JsonPrimitive(true) }
        u.answers["set"] = { p -> buildJsonObject { put("id", (p["item"] as JsonPrimitive).contentOrNull) } }
        u.answers["action"] = { JsonPrimitive(true) }
        u.answers["settings.list"] = { j("""[{"key":"accelerometer_rotation","value":"0"},{"key":"font_scale","value":"1.0"},{"key":"screen_brightness","value":"180"}]""") }
    }
}
