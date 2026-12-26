package org.librehu.bridge.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeDown
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.BatteryStd
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.GpsNotFixed
import androidx.compose.material.icons.filled.GpsOff
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Thermostat
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.util.Locale
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import org.librehu.bridge.R
import org.librehu.bridge.data.BridgeClient
import org.librehu.bridge.data.Notices
import org.librehu.bridge.data.Remote.bool
import org.librehu.bridge.data.Remote.long
import org.librehu.bridge.data.Remote.str
import org.librehu.bridge.data.attempt

/**
 * The head unit at a glance, live (the `values` event, every second): car battery, media keys, OBD values, GPS (fix,
 * satellites used / in view, their signals), temperatures, memory and storage, car values.
 */
@Composable
fun Dashboard(link: UnitLink) {
    val client = BridgeClient.get(LocalContext.current)
    val scope = rememberCoroutineScope()
    val values by client.values.collectAsStateWithLifecycle()
    // The head unit listens to the GPS only while this screen is really shown (not behind another app).
    if (link.info?.has("gps") == true) {
        LifecycleStartEffect(link.connected) {
            if (link.connected) client.post("gps.watch", buildJsonObject { put("on", true) })
            onStopOrDispose { if (link.connected) client.post("gps.watch", buildJsonObject { put("on", false) }) }
        }
    }
    if (!link.connected) return
    val v = values

    fun key(a: String) {
        scope.launch { attempt { client.call("key", buildJsonObject { put("action", a) }) }.onFailure(Notices::failed) }
    }
    PageList {
        if (v == null) {
            item { Waiting(stringResource(R.string.reading)) }
        } else {
            item { BatteryPanel(v["battery"] as? JsonObject) }
        }
        item { SectionTitle(stringResource(R.string.media)) }
        item { MediaPanel(::key) }
        val obd = (v?.get("obd") as? JsonObject).orEmpty().filterKeys { it != "BATTERY" }
        if (obd.isNotEmpty()) {
            item { SectionTitle(stringResource(R.string.live_values)) }
            item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), maxItemsInEachRow = 2) {
                    obd.forEach { (k, x) -> ValueTile(k, (x as? JsonPrimitive)?.contentOrNull) }
                }
            }
        }
        (v?.get("gps") as? JsonObject)?.let { g ->
            item { SectionTitle(stringResource(R.string.gps)) }
            item { GpsPanel(g) }
        }
        (v?.get("system") as? JsonObject)?.let { s ->
            item { SectionTitle(stringResource(R.string.system)) }
            item { SystemPanel(s) }
        }
        val car = (v?.get("car") as? JsonObject).orEmpty().entries.toList()
        if (car.isNotEmpty()) {
            item { SectionTitle(stringResource(R.string.car_values)) }
            items(car.size, key = { "car/${car[it].key}" }) { i ->
                val (k, x) = car[i]
                Line(k.substringAfter('/'), i, car.size, trailing = { Text((x as? JsonPrimitive)?.contentOrNull ?: "—", style = MaterialTheme.typography.titleMedium) })
            }
        }
        if (link.info != null && link.info.bridge < 2) {
            item { StatusCard(stringResource(R.string.update_service), Tone.INFO, Modifier.padding(top = 12.dp)) }
        }
    }
}

/** A share of a whole on a ring, what it is in its middle; the ring waves while [live] (battery charging). */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Ring(
    fraction: Float,
    color: Color,
    live: Boolean = false,
    content: @Composable () -> Unit,
) {
    val stroke = with(LocalDensity.current) { Stroke(8.dp.toPx(), cap = StrokeCap.Round) }
    Box(Modifier.size(112.dp).semantics(mergeDescendants = true) {}, Alignment.Center) {
        CircularWavyProgressIndicator(
            progress = { fraction },
            modifier = Modifier.size(112.dp).clearAndSetSemantics {},
            color = color,
            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            stroke = stroke,
            trackStroke = stroke,
            amplitude = { if (live) 1f else 0f },
        )
        Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) { content() }
    }
}

/** A few figures in the middle of a [Ring], smaller rather than cut. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun RingValue(text: String) =
    Text(text, style = MaterialTheme.typography.titleLargeEmphasized, maxLines = 1, softWrap = false, autoSize = TextAutoSize.StepBased(minFontSize = 12.sp, maxFontSize = 22.sp))

/** Car battery: its charge (engine off) or its voltage, and what it is doing. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun BatteryPanel(b: JsonObject?) {
    val c = MaterialTheme.colorScheme
    val context = LocalContext.current
    val volts = (b?.get("voltage") as? JsonPrimitive)?.doubleOrNull
    val percent = (b?.get("percent") as? JsonPrimitive)?.intOrNull?.takeIf { it >= 0 }
    val status = (b?.get("status") as? JsonPrimitive)?.contentOrNull
    val fraction = percent?.div(100f) ?: volts?.let { ((it - 11.5) / (15.0 - 11.5)).toFloat().coerceIn(0f, 1f) } ?: 0f
    val bad = status == "OVERVOLTAGE" || status == "NOT_CHARGING" || percent != null && percent < 30
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            Ring(fraction, if (bad) c.error else if (status == "CHARGING") c.good else c.primary, live = status == "CHARGING") {
                if (volts == null) Icon(Icons.Default.BatteryStd, null, tint = c.onSurfaceVariant)
                else RingValue(percent?.let { "$it %" } ?: String.format(LocalLocale.current.platformLocale, "%.1f V", volts))
            }
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.battery), style = MaterialTheme.typography.titleMediumEmphasized)
                Text(
                    if (b == null || volts == null) stringResource(R.string.battery_none) else Labels.battery(context, b, percent = false),
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (bad) c.error else c.onSurfaceVariant,
                )
            }
        }
    }
}

/** Media and volume keys of the head unit. */
@Composable
private fun MediaPanel(key: (String) -> Unit) =
    Panel {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
            IconKey(Icons.Default.SkipPrevious, stringResource(R.string.media_previous), { key("PREVIOUS") }, size = KeySize.MEDIUM, emphasis = Emphasis.TONAL)
            IconKey(Icons.Default.PlayArrow, stringResource(R.string.media_play), { key("PLAY_PAUSE") }, size = KeySize.LARGE, emphasis = Emphasis.FILLED)
            IconKey(Icons.Default.SkipNext, stringResource(R.string.media_next), { key("NEXT") }, size = KeySize.MEDIUM, emphasis = Emphasis.TONAL)
        }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
            IconKey(Icons.AutoMirrored.Filled.VolumeDown, stringResource(R.string.volume_down), { key("VOLUME_DOWN") }, size = KeySize.MEDIUM)
            IconKey(Icons.AutoMirrored.Filled.VolumeOff, stringResource(R.string.volume_mute), { key("MUTE") }, size = KeySize.MEDIUM)
            IconKey(Icons.AutoMirrored.Filled.VolumeUp, stringResource(R.string.volume_up), { key("VOLUME_UP") }, size = KeySize.MEDIUM)
        }
    }

/** One OBD value: the figure large, its unit after it. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun RowScope.ValueTile(
    key: String,
    value: String?,
) {
    val context = LocalContext.current
    val c = MaterialTheme.colorScheme
    Panel(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
        Icon(iconFor(key), null, tint = c.primary)
        Column {
            Text(
                buildAnnotatedString {
                    append(Labels.number(key, value))
                    withStyle(SpanStyle(fontSize = 0.6.em, color = c.onSurfaceVariant)) { append(" ${Labels.unit(context, key)}") }
                },
                style = MaterialTheme.typography.headlineSmallEmphasized,
                maxLines = 1,
                softWrap = false,
                autoSize = TextAutoSize.StepBased(minFontSize = 12.sp, maxFontSize = 24.sp),
            )
            Text(Labels.obd(context, key), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
        }
    }
}

/** GPS: satellites used / in view on a ring, each constellation, each signal; state and figures in words. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun GpsPanel(g: JsonObject) {
    val c = MaterialTheme.colorScheme
    val visible = g.long("visible").toInt()
    val used = g.long("used").toInt()
    val (icon: ImageVector, tint, state) =
        when {
            !g.bool("enabled") -> Triple(Icons.Default.GpsOff, c.onSurfaceVariant, R.string.gps_off)
            g.bool("fix") -> Triple(Icons.Default.GpsFixed, c.good, R.string.gps_fix)
            else -> Triple(Icons.Default.GpsNotFixed, c.warning, R.string.gps_searching)
        }
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            Ring(if (visible > 0) used.toFloat() / visible else 0f, tint) {
                RingValue("$used/$visible")
                Text(
                    stringResource(R.string.gps_sats),
                    style = MaterialTheme.typography.labelMedium,
                    color = c.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                    autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = 12.sp),
                )
            }
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(icon, null, tint = tint)
                    Text(stringResource(state), style = MaterialTheme.typography.titleMediumEmphasized)
                }
                val details =
                    listOfNotNull(
                        g["accuracyM"]?.let { stringResource(R.string.gps_accuracy, g.long("accuracyM")) },
                        g["speedKmh"]?.let { stringResource(R.string.gps_speed, g.long("speedKmh")) },
                        g["altitudeM"]?.let { stringResource(R.string.gps_altitude, g.long("altitudeM")) },
                        g["firstFixMs"]?.let { stringResource(R.string.gps_ttff, g.long("firstFixMs") / 1000.0) },
                        if (used > 0) stringResource(R.string.gps_cn0, g.long("cn0")) else null,
                    )
                if (details.isNotEmpty()) Text(details.joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
            }
        }
        val constellations = (g["constellations"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        if (constellations.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                constellations.forEach { k -> Pill("${k.str("name")} ${k.long("used")}/${k.long("visible")}", if (k.long("used") > 0) c.good else c.onSurfaceVariant) }
            }
        }
        val sats = (g["sats"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        if (sats.isNotEmpty()) SignalBars(sats, tint)
    }
}

/** One bar per satellite, its C/N0 (0 to 50 dB-Hz), coloured when it is used in the fix; said in words above. */
@Composable
private fun SignalBars(
    sats: List<JsonObject>,
    used: Color,
) {
    val idle = MaterialTheme.colorScheme.outlineVariant
    Canvas(Modifier.fillMaxWidth().height(56.dp)) {
        val w = size.width / sats.size
        sats.forEachIndexed { i, s ->
            val h = size.height * (s.long("cn0") / 50f).coerceIn(0.04f, 1f)
            drawRoundRect(if (s.bool("used")) used else idle, Offset(i * w + w * 0.15f, size.height - h), Size(w * 0.7f, h), CornerRadius(w * 0.35f))
        }
    }
}

/** Temperatures (the hottest first), processor, memory, storage, time since the start. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SystemPanel(s: JsonObject) {
    val c = MaterialTheme.colorScheme
    val context = LocalContext.current
    val temps =
        (s["temps"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.mapNotNull { t ->
            (t["c"] as? JsonPrimitive)?.doubleOrNull?.let { t.str("name") to it }
        }.sortedByDescending { it.second }

    fun colour(t: Double) = if (t >= 80) c.error else if (t >= 60) c.warning else c.good

    fun degrees(t: Double) = String.format(Locale.getDefault(), "%.0f °C", t)
    Panel {
        if (temps.isEmpty()) {
            Text(stringResource(R.string.system_no_temps), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Default.Thermostat, null, tint = colour(temps[0].second))
                Text(Labels.thermal(context, temps[0].first), style = MaterialTheme.typography.titleMediumEmphasized, modifier = Modifier.weight(1f))
                Text(degrees(temps[0].second), style = MaterialTheme.typography.headlineSmallEmphasized, color = colour(temps[0].second))
            }
            if (temps.size > 1) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    temps.drop(1).forEach { (name, t) -> Pill("${Labels.thermal(context, name)} ${degrees(t)}", colour(t)) }
                }
            }
        }
        val mhz = (s["cpuMhz"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.toLongOrNull() }.filter { it > 0 }
        val load = (s["load"] as? JsonArray).orEmpty().firstNotNullOfOrNull { (it as? JsonPrimitive)?.doubleOrNull }
        Text(
            listOfNotNull(
                if (mhz.isNotEmpty()) stringResource(R.string.system_cpu, mhz.size, mhz.max()) else null,
                load?.let { stringResource(R.string.system_load, it) },
                stringResource(R.string.system_uptime, s.long("uptimeS") / 3600, s.long("uptimeS") % 3600 / 60),
            ).joinToString(" · "),
            style = MaterialTheme.typography.bodyMedium,
            color = c.onSurfaceVariant,
        )
        Usage(stringResource(R.string.system_memory), s.long("memTotal") - s.long("memFree"), s.long("memTotal"))
        (s["data"] as? JsonObject)?.let { Usage(stringResource(R.string.system_data), it.long("total") - it.long("free"), it.long("total")) }
        (s["sdcard"] as? JsonObject)?.let { Usage(stringResource(R.string.system_sdcard), it.long("total") - it.long("free"), it.long("total")) }
    }
}

@Composable
private fun Usage(
    label: String,
    used: Long,
    total: Long,
) {
    if (total <= 0) return
    val context = LocalContext.current
    val c = MaterialTheme.colorScheme
    val f = (used.toFloat() / total).coerceIn(0f, 1f)
    Column(Modifier.semantics(mergeDescendants = true) {}, Arrangement.spacedBy(6.dp)) {
        FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            Text("${Labels.bytes(context, used)} / ${Labels.bytes(context, total)}", style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
        }
        LinearProgressIndicator({ f }, Modifier.fillMaxWidth().heightIn(min = 8.dp), color = if (f > 0.9f) c.error else c.primary, drawStopIndicator = {})
    }
}
