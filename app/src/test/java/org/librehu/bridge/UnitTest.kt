package org.librehu.bridge

import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.librehu.bridge.data.Units

class UnitTest : AppTest() {
    @Test fun control_opensTheUnit() {
        val u = unit("Demo")
        start()
        tap("Demo")
        until("values") { shows("64 %") }
        assertTrue(u.count("hello") > 0)
    }

    @Test fun unit_openedDirectly_thenSecondUnit_closesTheFirst() {
        val a = unit("UnitA"); val b = unit("UnitB")
        start(); tap("UnitA"); until("A") { shows("64 %") }
        back(); tap("UnitB"); until("B") { b.count("hello") > 0 }
        settle(500)
        assertEquals("links left open on UnitA", 0, a.open)
    }

    @Test fun rotation_keepsThePlace() {
        unit("Demo")
        start(); tap("Demo"); until("on") { shows("64 %") }
        app.recreate()
        settle(1_500)
        assertTrue("back on the first screen after a rotation", shows("64 %"))
    }

    @Test fun linkLost_comesBackByItself() {
        val u = unit("Demo")
        start(); tap("Demo"); until("on") { shows("64 %") }
        val n = u.accepted
        u.drop()
        settle(12_000)
        println("link lost: ${u.accepted - n} new connection in 12 s; failed banner: ${shows("failed")}")
        assertTrue("no new try in 12 s", u.accepted > n)
    }

    @Test fun dashboard_withoutLink_doesNotBlameTheObdAdapter() {
        val u = unit("Demo")
        u.close()
        start(); tap("Demo")
        until("failed") { shows("not reachable") }
        val none = context.getString(R.string.battery_none)
        assertFalse("no link, yet the app says '$none'", shows(none))
    }

    @Test fun background_stopsTheGpsWatch() {
        val u = unit("Demo")
        start(); tap("Demo"); until("watch on") { u.count("gps.watch") > 0 }
        app.moveToState(Lifecycle.State.CREATED)
        settle(2_000)
        val last = u.calls.last { it.first == "gps.watch" }.second["on"]
        println("in the background: gps.watch on=$last, link open=${u.open}")
        assertEquals("false", last.toString())
    }

    @Test fun forget_tellsTheHeadUnitOrCloses() {
        val u = unit("Demo")
        start(); tap("Demo"); until("on") { shows("64 %") }
        back()
        until("home") { shows("Demo") }
        rule.onAllNodes(hasContentDescription(context.getString(R.string.forget)) and hasClickAction()).onFirst().performClick()
        rule.waitForIdle()
        rule.onAllNodes(hasText(context.getString(R.string.forget)) and hasClickAction()).onLast().performClick()
        until("forgotten") { Units.get(context).units.value.isEmpty() }
        settle(1_500)
        println("forgotten: 'forget' sent ${u.count("forget")}, links open ${u.open}")
        assertTrue("forgotten on the phone, link still open and the head unit was not told", u.open == 0 || u.count("forget") > 0)
    }
}
