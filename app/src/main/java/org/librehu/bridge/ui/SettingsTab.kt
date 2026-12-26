package org.librehu.bridge.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.librehu.bridge.R
import org.librehu.bridge.data.BridgeClient
import org.librehu.bridge.data.PageRef
import org.librehu.bridge.data.Remote.str

/** One setting found by the search. */
private class Hit(
    val page: PageRef,
    val item: String,
    val label: String,
)

/**
 * Every settings page the head unit describes, LibreHU-service's first then each LibreHU app's (grouped under its name),
 * and a search through all their items: the pages not read yet are read when the first letter is typed. A page that
 * could not be read is named: the search says when it does not know.
 */
@Composable
fun SettingsTab(
    link: UnitLink,
    openPage: (id: String, title: String, item: String?) -> Unit,
) {
    val client = BridgeClient.get(LocalContext.current)
    val pages by link.data.pages.collectAsStateWithLifecycle()
    val items by link.data.items.collectAsStateWithLifecycle()
    val unread by link.data.unread.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    val loading = rememberLoading(link.connected) { link.data.loadPages(client) }
    var indexing by remember { mutableStateOf(false) }
    var tries by remember { mutableIntStateOf(0) }
    val searching = query.isNotBlank()
    LaunchedEffect(searching, pages, link.connected, tries) {
        if (!searching || pages == null || !link.connected) return@LaunchedEffect
        indexing = true
        try {
            link.data.loadAllPages(client)
        } finally {
            indexing = false
        }
    }
    PageList {
        item(key = "search") { SearchField(query, stringResource(R.string.settings_search), Modifier.padding(bottom = 8.dp)) { query = it } }
        loadingState(loading, pages == null, R.string.reading)
        val all = pages.orEmpty()
        if (searching) {
            val q = query.trim()
            val hits =
                all.flatMap { p ->
                    val found = items[p.id].orEmpty().filter { it.str("type") != "section" && (it.str("label").contains(q, true) || it.str("hint").contains(q, true)) }
                    found.map { Hit(p, it.str("id"), it.str("label")) }.ifEmpty { if (p.title.contains(q, true)) listOf(Hit(p, "", p.title)) else emptyList() }
                }
            items(hits.size, key = { "hit/$it/${hits[it].page.id}/${hits[it].item}" }) { i ->
                val h = hits[i]
                Line(h.label, i, hits.size, text = "${appName(h.page.pkg)} › ${h.page.title}", icon = pageIcon(h.page.icon), trailing = { Arrow() }) {
                    openPage(h.page.id, h.page.title, h.item.ifEmpty { null })
                }
            }
            val missing = all.filter { it.id in unread }
            if (indexing) {
                item(key = "indexing") { Waiting(stringResource(R.string.settings_indexing)) }
            } else if (missing.isNotEmpty()) {
                item(key = "unread") {
                    StatusCard(stringResource(R.string.settings_unread, missing.joinToString { it.title }), Tone.WARNING, Modifier.padding(top = 8.dp)) {
                        ActionButton(stringResource(R.string.retry), { tries++ }, icon = Icons.Default.Refresh, emphasis = Emphasis.TEXT)
                    }
                }
            } else if (hits.isEmpty() && pages != null) {
                item(key = "nothing") { Nothing(stringResource(R.string.settings_nothing, q)) }
            }
        } else {
            all.groupBy { it.pkg }.forEach { (pkg, list) ->
                item(key = "app/$pkg") { SectionTitle(appName(pkg)) }
                items(list.size, key = { list[it].id }) { i ->
                    val p = list[i]
                    Line(p.title, i, list.size, icon = pageIcon(p.icon), trailing = { Arrow() }) { openPage(p.id, p.title, null) }
                }
            }
            if (pages?.isEmpty() == true) item(key = "none") { Nothing(stringResource(R.string.settings_none)) }
        }
    }
}

/** This row opens another page. */
@Composable
fun Arrow() = Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)

/** Name of a LibreHU app from its package (the pages' prefix). */
private fun appName(pkg: String): String =
    when (pkg) {
        "org.librehu.service" -> "LibreHU-service"
        "org.librehu.launcher" -> "Launcher"
        "org.librehu.fm" -> "Radio FM"
        "org.librehu.dialer" -> "Dialer"
        "org.librehu.widgets" -> "Widgets"
        "org.librehu.btnremap" -> "BtnRemap"
        "org.librehu.easysource" -> "EasySource"
        "org.librehu.disc" -> "Disc"
        "org.librehu.dashcam" -> "Dashcam"
        "org.librehu.ota" -> "LibreHU Apps"
        "org.librehu.helper" -> "Helper"
        "org.librehu.headunit" -> "Android Auto"
        "org.librehu.carplay" -> "CarPlay"
        "com.llsl.viper4android" -> "ViPER4Android"
        else -> pkg.substringAfterLast('.')
    }
