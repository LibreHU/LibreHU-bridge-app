package org.librehu.bridge

import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppsTest : AppTest() {
    @Test fun apps_areThoseOfTheUnitShown() {
        unit("UnitA").answers["apps"] = { Json.parseToJsonElement("""[{"pkg":"a.a","label":"AppOfA","system":false,"icon":""}]""") }
        unit("UnitB").answers["apps"] = { Json.parseToJsonElement("""[{"pkg":"b.b","label":"AppOfB","system":false,"icon":""}]""") }
        start()
        tap("UnitA")
        until("A connected") { shows("64 %") }
        tap("Apps")
        until("A's apps") { shows("AppOfA") }
        back()
        tap("UnitB")
        until("B connected") { !shows("UnitA") }
        tap("Apps")
        settle(2_000)
        assertFalse("the apps of UnitA are shown for UnitB", shows("AppOfA"))
        assertTrue(shows("AppOfB"))
    }

    @Test fun launch_refused_isNotSaidStarted() {
        unit("Demo").answers["launch"] = { JsonPrimitive(false) }
        start(); tap("Demo"); until("on") { shows("64 %") }
        tap("Apps"); tap("Radio FM")
        settle(300)
        if (shows("on the head unit")) runCatching { rule.onAllNodes(hasText("on the head unit", substring = true) and hasClickAction()).onLast().performClick() }
        settle(1_500)
        println("launch=false -> toast '${toast()}'")
        assertFalse("the head unit said false, the phone says '${toast()}'", toast().contains("start", true))
    }

    @Test fun reboot_refused_isNotSaidRestarting() {
        val u = unit("Demo")
        u.answers["reboot"] = { JsonPrimitive(false) }
        start(); tap("Demo"); until("on") { shows("64 %") }
        tap("Tools")
        val label = context.getString(R.string.tools_recovery)
        tap(label)
        rule.onAllNodes(hasText(context.getString(R.string.tools_confirm)) and hasClickAction()).onLast().performClick()
        until("reboot sent") { u.count("reboot") > 0 }
        settle(1_000)
        println("reboot=false -> toast '${toast()}'")
        assertFalse("the head unit said false, the phone says '${toast()}'", toast() == context.getString(R.string.tools_rebooting))
    }

    @Test fun apps_openedTooEarly_loadOnceConnected() {
        val u = unit("Demo", delay = 1_500)
        start(); tap("Demo"); tap("Apps")
        until("connected") { u.count("hello") > 0 }
        settle(2_500)
        println("apps asked ${u.count("apps")} times; 'not connected' shown: ${shows("not connected")}")
        assertTrue("connected, but the Apps tab still says 'not connected'", shows("Radio FM"))
    }
}
