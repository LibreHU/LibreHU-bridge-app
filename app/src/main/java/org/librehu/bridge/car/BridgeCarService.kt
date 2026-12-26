package org.librehu.bridge.car

import android.content.Intent
import androidx.car.app.CarAppService
import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.Screen
import androidx.car.app.Session
import androidx.car.app.constraints.ConstraintManager
import androidx.car.app.model.Action
import androidx.car.app.model.ItemList
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.Template
import androidx.car.app.model.Toggle
import androidx.car.app.validation.HostValidator
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import org.librehu.bridge.R
import org.librehu.bridge.data.BridgeClient
import org.librehu.bridge.data.HeadUnit
import org.librehu.bridge.data.LinkState
import org.librehu.bridge.data.PageRef
import org.librehu.bridge.data.Remote.bool
import org.librehu.bridge.data.Remote.obj
import org.librehu.bridge.data.Remote.str
import org.librehu.bridge.data.UnitData
import org.librehu.bridge.data.Units
import org.librehu.bridge.data.attempt
import org.librehu.bridge.data.explain
import org.librehu.bridge.ui.Labels

/**
 * The LibreHU app in Android Auto (Car App Library, IoT category): the car battery and OBD values of the head unit used
 * last, and its on / off settings as quick toggles. Only Android Auto hosts signed by Google are accepted (the library's
 * allow list).
 */
class BridgeCarService : CarAppService() {
    override fun createHostValidator(): HostValidator =
        HostValidator
            .Builder(applicationContext)
            .addAllowedHosts(androidx.car.app.R.array.hosts_allowlist_sample)
            .build()

    override fun onCreateSession(): Session =
        object : Session() {
            override fun onCreateScreen(intent: Intent): Screen = ValuesScreen(carContext)
        }
}

/** What a line of a list says and does. */
internal class Entry(
    val title: String,
    val text: String? = null,
    /** On / off; null when the line is not a switch. */
    val on: Boolean? = null,
    /** Opens another list. */
    val open: (() -> Screen)? = null,
    val onChange: ((Boolean) -> Unit)? = null,
) {
    /** What is seen: a list that shows the same is not sent again. */
    val seen get() = listOf(title, text, on)
}

/**
 * A list that follows the head unit: sent to the car when what it shows changes, and at most every [REFRESH_MS]. The host
 * takes a limited number of lines (6 as a rule): the others are behind "More".
 */
internal abstract class LiveList(
    context: CarContext,
    private val title: Int,
    private val from: Int = 0,
) : Screen(context) {
    protected val client = BridgeClient.get(context)
    private var entries: List<Entry> = emptyList()

    /** Said instead of an empty list; null: still waiting. */
    private var message: String? = null
    private var again = 0

    /** Lines to show, or why there are none (null: wait). */
    protected abstract fun content(): Pair<List<Entry>, String?>

    protected abstract val changes: Flow<Any?>

    /** The same list from its line [from] on, behind "More". */
    protected abstract fun rest(from: Int): Screen

    /** Starts [block] while the list is shown. */
    protected fun whileShown(block: suspend () -> Unit) {
        lifecycleScope.launch { repeatOnLifecycle(Lifecycle.State.STARTED) { block() } }
    }

    protected fun follow() =
        whileShown {
            changes.conflate().collect {
                if (update()) {
                    invalidate()
                    delay(REFRESH_MS)
                }
            }
        }

    /** Reads what to show; true when it changed. */
    private fun update(): Boolean {
        val (e, m) = content()
        val same = e.map { it.seen } == entries.map { it.seen } && m == message
        entries = e
        message = m
        return !same
    }

    /** Sends the list again as the head unit has it: a switch that was refused goes back. */
    protected fun redraw() {
        again++
        update()
        invalidate()
    }

    override fun onGetTemplate(): Template {
        update()
        val b = ListTemplate.Builder().setTitle(carContext.getString(title)).setHeaderAction(if (screenManager.stackSize > 1) Action.BACK else Action.APP_ICON)
        val m = message
        if (entries.isEmpty() && m == null) return b.setLoading(true).build()
        val list = ItemList.Builder()
        if (entries.isEmpty()) {
            list.setNoItemsMessage(m.orEmpty())
        } else {
            val limit = limit()
            val left = entries.drop(from)
            left.take(if (left.size > limit) limit - 1 else limit).forEach { list.addItem(row(it)) }
            if (left.size > limit) list.addItem(row(Entry(carContext.getString(R.string.car_more), open = { rest(from + limit - 1) })))
        }
        return b.setSingleList(list.build()).build()
    }

    private fun row(e: Entry): Row {
        val r = Row.Builder().setTitle(e.title.ifEmpty { "—" })
        if (!e.text.isNullOrEmpty()) r.addText(e.text)
        e.on?.let { on -> r.setToggle(Toggle.Builder { e.onChange?.invoke(it) }.setChecked(on).build()) }
        e.open?.let { open -> r.setBrowsable(true).setOnClickListener { screenManager.push(open()) } }
        return r.build()
    }

    private fun limit(): Int =
        if (carContext.carAppApiLevel < 2) {
            LINES
        } else {
            runCatching { carContext.getCarService(ConstraintManager::class.java).getContentLimit(ConstraintManager.CONTENT_LIMIT_TYPE_LIST) }.getOrDefault(LINES)
        }

    /** Why the head unit's values are not there; null while connecting. */
    protected fun trouble(unit: HeadUnit?): String? {
        val s = client.state.value
        return when {
            unit == null -> carContext.getString(R.string.car_no_unit)
            s is LinkState.Failed -> s.cause.explain(carContext)
            else -> null
        }
    }

    protected fun connected(unit: HeadUnit?) = unit != null && (client.state.value as? LinkState.Connected)?.unit?.fingerprint == unit.fingerprint

    companion object {
        private const val LINES = 6
        private const val REFRESH_MS = 2_000L
    }
}

/** Car battery and OBD values, live, then the quick settings and the other head units. */
internal class ValuesScreen(
    context: CarContext,
    from: Int = 0,
) : LiveList(context, R.string.app_name, from) {
    private val units = Units.get(context)
    private val unit: HeadUnit? get() = units.last
    override val changes: Flow<Any?> = combine(client.state, client.values, units.units) { s, v, u -> Triple(s, v, u) }

    init {
        // The phone's screens choose the head unit; here, only a link nobody uses is taken.
        whileShown { unit?.let { client.keep(it, steal = false) } }
        follow()
    }

    override fun rest(from: Int): Screen = ValuesScreen(carContext, from)

    override fun content(): Pair<List<Entry>, String?> {
        val u = unit
        val others = if (units.units.value.size > 1) listOf(Entry(carContext.getString(R.string.your_units), u?.name, open = { UnitsScreen(carContext) })) else emptyList()
        if (!connected(u)) return trouble(u).let { if (it == null || others.isEmpty()) emptyList<Entry>() to it else listOf(Entry(it)) + others to null }
        val values = client.values.value
        val battery = (values?.get("battery") as? JsonObject)?.let { Entry(carContext.getString(R.string.obd_battery), Labels.battery(carContext, it)) }
        val obd = (values?.get("obd") as? JsonObject).orEmpty()
        val live =
            OBD.mapNotNull { k ->
                (obd[k] as? JsonPrimitive)?.contentOrNull?.let { Entry(Labels.obd(carContext, k), Labels.format(carContext, k, it)) }
            }
        // First: always on the first screen, whatever the car gives.
        val quick = Entry(carContext.getString(R.string.car_quick), open = { PagesScreen(carContext, u!!) })
        return listOf(quick) + listOfNotNull(battery) + live + others to null
    }

    companion object {
        private val OBD = listOf("SPEED", "RPM", "COOLANT_TEMP", "FUEL_LEVEL", "OIL_TEMP")
    }
}

/** The head units paired with the phone: the one touched is shown from then on. */
internal class UnitsScreen(
    context: CarContext,
    from: Int = 0,
) : LiveList(context, R.string.your_units, from) {
    private val units = Units.get(context)
    override val changes: Flow<Any?> = units.units

    init {
        follow()
    }

    override fun rest(from: Int): Screen = UnitsScreen(carContext, from)

    override fun content(): Pair<List<Entry>, String?> =
        units.units.value.map { u ->
            Entry(u.name, open = {
                units.use(u.fingerprint)
                client.disconnect()
                screenManager.popToRoot()
                ValuesScreen(carContext)
            })
        } to null
}

/** Service pages offered in Android Auto; its others (rear view setup, tweaks, Android Auto's own settings…) stay on the phone. */
private val DRIVING = setOf("android", "audio", "display", "lights")

/** Pages with on / off settings that matter while driving: the service's, then the other LibreHU apps'. */
internal class PagesScreen(
    context: CarContext,
    private val unit: HeadUnit,
    from: Int = 0,
) : LiveList(context, R.string.car_quick, from) {
    private val data = UnitData.of(unit.fingerprint)
    private var read = false
    private var error: String? = null
    override val changes: Flow<Any?> = combine(client.state, data.pages, data.items) { s, p, i -> Triple(s, p, i) }

    init {
        whileShown { client.keep(unit, steal = false) }
        whileShown {
            client.state.collect { if (connected(unit) && !read) load() }
        }
        follow()
    }

    private suspend fun load() {
        attempt {
            data.loadPages(client)
            data.loadAllPages(client) { it.offered }
        }.onSuccess { read = true }.onFailure { error = it.explain(carContext) }
        redraw()
    }

    override fun rest(from: Int): Screen = PagesScreen(carContext, unit, from)

    override fun content(): Pair<List<Entry>, String?> {
        val pages = data.pages.value.orEmpty().filter { p -> p.offered && data.items.value[p.id].orEmpty().any { it.str("type") == "switch" } }
        val list = pages.map { p -> Entry(p.title, open = { TogglesScreen(carContext, unit, p) }) }
        return list to if (list.isNotEmpty()) null else trouble(unit) ?: error ?: if (read) carContext.getString(R.string.settings_none) else null
    }

    private val PageRef.offered get() = pkg != SERVICE || id.substringAfter(':') in DRIVING

    companion object {
        private const val SERVICE = "org.librehu.service"
    }
}

/** The on / off settings of one page. */
internal class TogglesScreen(
    context: CarContext,
    private val unit: HeadUnit,
    private val page: PageRef,
    from: Int = 0,
) : LiveList(context, R.string.car_quick, from) {
    private val data = UnitData.of(unit.fingerprint)
    override val changes: Flow<Any?> = combine(client.state, data.items) { s, i -> s to i }.distinctUntilChanged()

    init {
        whileShown { client.keep(unit, steal = false) }
        follow()
    }

    override fun rest(from: Int): Screen = TogglesScreen(carContext, unit, page, from)

    override fun content(): Pair<List<Entry>, String?> {
        if (!connected(unit)) return emptyList<Entry>() to trouble(unit)
        return data.items.value[page.id].orEmpty().filter { it.str("type") == "switch" }.map { item ->
            Entry(item.str("label"), on = item.bool("value"), onChange = { set(item.str("id"), it) })
        } to null
    }

    private fun set(
        item: String,
        on: Boolean,
    ) {
        lifecycleScope.launch {
            attempt {
                data.send(client, page.id, item, JsonPrimitive(on))
                data.loadPage(client, page.id)
            }.onFailure {
                CarToast.makeText(carContext, it.explain(carContext), CarToast.LENGTH_LONG).show()
                redraw()
            }
        }
    }
}
