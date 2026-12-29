package org.librehu.bridge.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.librehu.bridge.data.Remote.bool
import org.librehu.bridge.data.Remote.long
import org.librehu.bridge.data.Remote.obj
import org.librehu.bridge.data.Remote.objects
import org.librehu.bridge.data.Remote.str
import java.util.concurrent.ConcurrentHashMap

/** A settings page of the head unit: LibreHU-service's or one of the LibreHU apps' (`package:page`). */
data class PageRef(
    val id: String,
    val title: String,
    val icon: String,
) {
    val pkg get() = id.substringBefore(':')
}

/** An app of the head unit's launcher list; its icon is decoded when it is first shown. */
class RemoteApp(
    val pkg: String,
    val label: String,
    val system: Boolean,
    private val png: String,
) {
    @Volatile
    var icon: Bitmap? = null
        private set

    suspend fun decode(): Bitmap? =
        icon ?: withContext(Dispatchers.Default) {
            runCatching {
                val b = Base64.decode(png, Base64.DEFAULT)
                BitmapFactory.decodeByteArray(b, 0, b.size)
            }.getOrNull()?.also { icon = it }
        }
}

/**
 * What was read from one head unit, kept while the app runs: shown at once when a tab, a page or the link comes back, and
 * never mixed with another head unit's.
 */
class UnitData private constructor() {
    private val _info = MutableStateFlow<UnitInfo?>(null)
    val info: StateFlow<UnitInfo?> = _info.asStateFlow()
    private val _pages = MutableStateFlow<List<PageRef>?>(null)
    val pages: StateFlow<List<PageRef>?> = _pages.asStateFlow()
    private val _apps = MutableStateFlow<List<RemoteApp>?>(null)
    val apps: StateFlow<List<RemoteApp>?> = _apps.asStateFlow()

    /** Items of the pages read so far, by page. */
    private val _items = MutableStateFlow<Map<String, List<JsonObject>>>(emptyMap())
    val items: StateFlow<Map<String, List<JsonObject>>> = _items.asStateFlow()

    /** Pages that change by themselves now (a download under way): how often to read them again, in milliseconds. */
    private val _refresh = MutableStateFlow<Map<String, Long>>(emptyMap())
    val refresh: StateFlow<Map<String, Long>> = _refresh.asStateFlow()

    /** Pages the head unit could not give at the last try. */
    private val _unread = MutableStateFlow<Set<String>>(emptySet())
    val unread: StateFlow<Set<String>> = _unread.asStateFlow()

    suspend fun loadInfo(c: BridgeClient) {
        _info.value = Remote.hello(c)
    }

    suspend fun loadPages(c: BridgeClient) {
        _pages.value = c.call("pages").objects().map { PageRef(it.str("id"), it.str("title"), it.str("icon")) }
    }

    suspend fun loadApps(c: BridgeClient) {
        _apps.value = c.call("apps", timeoutMs = 60_000).objects().map { RemoteApp(it.str("pkg"), it.str("label"), it.bool("system"), it.str("icon")) }
    }

    suspend fun loadPage(
        c: BridgeClient,
        id: String,
    ): List<JsonObject> {
        val page = c.call("page", buildJsonObject { put("id", id) }, 30_000).obj()
        val items = (page["items"] ?: throw LinkException(LinkError.APP_SILENT, "no items")).objects()
        val every = page.long("refresh")
        _items.update { it + (id to items) }
        _refresh.update { if (every > 0) it + (id to every.coerceAtLeast(MIN_REFRESH_MS)) else it - id }
        _unread.update { it - id }
        return items
    }

    /** Reads the pages not read yet ([wanted] ones), several requests under way at once: the head unit's answers follow each other. */
    suspend fun loadAllPages(
        c: BridgeClient,
        wanted: (PageRef) -> Boolean = { true },
    ) =
        coroutineScope {
            val gate = Semaphore(PARALLEL)
            val left = pages.value.orEmpty().filter { it.id !in items.value && wanted(it) }
            _unread.value = emptySet()
            left.forEach { p ->
                launch {
                    gate.withPermit { attempt { loadPage(c, p.id) }.onFailure { _unread.update { it + p.id } } }
                }
            }
        }

    /** Changes [item] of [page] ([value] null: a button), and keeps what the head unit says it became. */
    suspend fun send(
        c: BridgeClient,
        page: String,
        item: String,
        value: JsonElement?,
    ) {
        val r =
            c.call(
                if (value == null) "action" else "set",
                buildJsonObject {
                    put("page", page)
                    put("item", item)
                    if (value != null) put("value", value)
                },
                30_000,
            )
        val now = (r as? JsonObject)?.takeIf { it.str("type").isNotEmpty() } ?: return
        _items.update { all -> all + (page to all[page].orEmpty().map { if (it.str("id") == item) now else it }) }
    }

    companion object {
        private const val PARALLEL = 4
        private const val MIN_REFRESH_MS = 1_000L
        private val all = ConcurrentHashMap<String, UnitData>()

        fun of(fingerprint: String): UnitData = all.getOrPut(fingerprint) { UnitData() }

        fun forget(fingerprint: String) {
            all.remove(fingerprint)
        }
    }
}
