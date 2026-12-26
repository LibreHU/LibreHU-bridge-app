package org.librehu.bridge.data

import android.util.Base64
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.InputStream
import java.io.OutputStream

/** What the head unit's service offers (`hello`): bridge level 2 brings apps, reboots, system, GPS, files, logs, Android settings. */
data class UnitInfo(
    val name: String,
    val api: Int,
    val bridge: Int,
    val features: Set<String>,
    val root: Boolean,
    val rootFiles: Boolean,
) {
    fun has(feature: String) = feature in features
}

/** One entry of a folder of the head unit. */
data class RemoteFile(
    val name: String,
    val dir: Boolean,
    val size: Long,
    val mtime: Long,
)

/** Typed requests of the bridge (LibreHU-service docs/bridge.md); each throws [LinkException] when it did not work. */
object Remote {
    /** Piece of a file per request: the service's largest (512 KiB), a multiple of 4096 as root reads need. */
    private const val CHUNK = 512 * 1024

    /** How long a copy waits for a lost link to come back. */
    private const val RESUME_MS = 60_000L

    suspend fun hello(c: BridgeClient): UnitInfo {
        val o = c.call("hello").obj()
        return UnitInfo(
            o.str("unit"),
            o.long("api").toInt(),
            o.long("bridge").toInt().coerceAtLeast(1),
            (o["features"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.toSet(),
            o.bool("root"),
            o.bool("rootFiles"),
        )
    }

    /** Storages of the head unit: path to kind (internal, removable, system). */
    suspend fun roots(c: BridgeClient): List<Pair<String, String>> = c.call("fs.roots").objects().map { it.str("path") to it.str("kind") }

    suspend fun list(
        c: BridgeClient,
        path: String,
    ): List<RemoteFile> =
        simple(c, "fs.list", "path" to path).objects().map { RemoteFile(it.str("name"), it.bool("dir"), it.long("size"), it.long("mtime")) }

    /**
     * Copies the head unit's [path] into [out], [progress] with the bytes done and the size. A link lost on the way and
     * back within a minute: the copy goes on where it was. A file shorter than announced is an error.
     */
    suspend fun download(
        c: BridgeClient,
        path: String,
        out: OutputStream,
        progress: (Long, Long) -> Unit,
    ) {
        val unit = (c.state.value as? LinkState.Connected)?.unit?.fingerprint
        var offset = 0L
        while (true) {
            currentCoroutineContext().ensureActive()
            val r =
                try {
                    c
                        .call(
                            "fs.read",
                            buildJsonObject {
                                put("path", path)
                                put("offset", offset)
                                put("length", CHUNK)
                            },
                            60_000,
                        ).obj()
                } catch (e: LinkException) {
                    if (e.error !in RESUMABLE) throw e
                    withTimeoutOrNull(RESUME_MS) { c.state.first { (it as? LinkState.Connected)?.unit?.fingerprint == unit } } ?: throw e
                    continue
                }
            val data = Base64.decode(r.str("data"), Base64.DEFAULT)
            out.write(data)
            offset += data.size
            val size = r.long("size")
            progress(offset, size)
            if (r.bool("eof")) return
            if (data.isEmpty()) {
                if (offset < size) throw LinkException(LinkError.FILE, "$offset of $size bytes")
                return
            }
        }
    }

    private val RESUMABLE = setOf(LinkError.LOST, LinkError.NOT_CONNECTED, LinkError.NO_ANSWER)

    /**
     * Writes [input] ([size] bytes, -1 unknown) to the head unit's [path], in pieces, under a temporary name put in place
     * at the end: a copy that stops half-way leaves the file that was there as it was, and nothing behind it.
     */
    suspend fun upload(
        c: BridgeClient,
        input: InputStream,
        size: Long,
        path: String,
        progress: (Long, Long) -> Unit,
    ) {
        val part = "$path.part"
        try {
            val buf = ByteArray(CHUNK / 2)
            var offset = 0L
            while (true) {
                currentCoroutineContext().ensureActive()
                var n = 0
                while (n < buf.size) {
                    val k = input.read(buf, n, buf.size - n)
                    if (k < 0) break
                    n += k
                }
                if (n == 0 && offset > 0) break
                c.call(
                    "fs.write",
                    buildJsonObject {
                        put("path", part)
                        put("offset", offset)
                        put("data", Base64.encodeToString(buf, 0, n, Base64.NO_WRAP))
                    },
                    60_000,
                )
                offset += n
                progress(offset, size)
                if (n < buf.size) break
            }
            if (size > 0 && offset != size) throw LinkException(LinkError.FILE, "$offset of $size bytes read on the phone")
            simple(c, "fs.rename", "from" to part, "to" to path)
        } catch (e: Exception) {
            withContext(NonCancellable) { runCatching { simple(c, "fs.delete", "path" to part, timeoutMs = 5_000) } }
            throw e
        }
    }

    /** A request whose parameters are all texts. */
    suspend fun simple(
        c: BridgeClient,
        method: String,
        vararg params: Pair<String, String>,
        timeoutMs: Long = 30_000,
    ): JsonElement = c.call(method, buildJsonObject { params.forEach { (k, v) -> put(k, v) } }, timeoutMs)

    /** A file name free in a folder that has [taken]: "photo.jpg" gives "photo (1).jpg". */
    fun freeName(
        name: String,
        taken: Collection<String>,
    ): String {
        val dot = name.lastIndexOf('.').takeIf { it > 0 } ?: name.length
        return generateSequence(1) { it + 1 }.map { "${name.substring(0, dot)} ($it)${name.substring(dot)}" }.first { n -> taken.none { it.equals(n, ignoreCase = true) } }
    }

    fun JsonElement.obj() = this as? JsonObject ?: throw LinkException(LinkError.OLD_SERVICE, "not an object")

    fun JsonElement.objects(): List<JsonObject> = (this as? JsonArray ?: throw LinkException(LinkError.OLD_SERVICE, "not a list")).mapNotNull { it as? JsonObject }

    fun JsonObject.str(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull.orEmpty()

    fun JsonObject.long(k: String) = (this[k] as? JsonPrimitive)?.longOrNull ?: 0L

    fun JsonObject.bool(k: String) = (this[k] as? JsonPrimitive)?.booleanOrNull ?: false
}
