package org.librehu.bridge

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class SettingsTest : AppTest() {
    @Test fun slider_canReachEveryValue() {
        val u = unit("Demo")
        start(); tap("Demo"); tap("Settings"); tap("Son")
        until("page") { shows("Fréquence") }
        val sliders = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress))
        sliders.onLast().performSemanticsAction(SemanticsActions.SetProgress) { it(1000f) }
        until("sent") { u.count("set") > 0 }
        val sent = (u.calls.last { it.first == "set" }.second["value"] as JsonPrimitive).contentOrNull
        println("slider 20..20000: asked 1000, sent $sent")
        assertEquals("1000", sent)
    }

    @Test fun dialog_staysOnItsOwnButton() {
        val u = unit("Demo")
        val before = """{"items":[{"type":"switch","id":"sw","label":"Mode","value":false},{"type":"button","id":"test","label":"Play a test sound","confirm":true}]}"""
        val after = """{"items":[{"type":"switch","id":"sw","label":"Mode","value":true},{"type":"button","id":"erase","label":"Erase everything","confirm":true},{"type":"button","id":"test","label":"Play a test sound","confirm":true}]}"""
        var on = false
        u.answers["page"] = { if (on) Thread.sleep(1_200); Json.parseToJsonElement(if (on) after else before) }
        u.answers["set"] = { on = true; Json.parseToJsonElement("""{"type":"switch","id":"sw","label":"Mode","value":true}""") }
        start(); tap("Demo"); tap("Settings"); tap("Son")
        until("page") { shows("Play a test sound") }
        rule.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, androidx.compose.ui.semantics.Role.Switch)).onFirst().performClick()
        until("set") { on }
        tap("Play a test sound")
        until("page read again") { shows("Erase everything") }
        settle(300)
        rule.onAllNodes(hasText("OK") and hasClickAction()).onFirst().performClick()
        until("action") { u.count("action") > 0 }
        val done = (u.calls.last { it.first == "action" }.second["item"] as JsonPrimitive).content
        println("confirmed 'Play a test sound', action sent: $done")
        assertEquals("test", done)
    }

    @Test fun page_followsAnUpdateWhileItRuns() {
        val u = unit("Demo")
        var reads = 0
        u.answers["page"] = {
            reads++
            Json.parseToJsonElement(
                if (reads < 4) {
                    """{"refresh":1500,"items":[{"type":"info","id":"v","label":"LibreHU FM","value":"Downloading $reads","progress":0.$reads}]}"""
                } else {
                    """{"items":[{"type":"info","id":"v","label":"LibreHU FM","value":"Up to date"}]}"""
                },
            )
        }
        start(); tap("Demo"); tap("Settings"); tap("Son")
        until("first") { shows("Downloading") }
        until("each step, then the end", 12_000) { rule.mainClock.advanceTimeBy(500); shows("Up to date") }
        val last = reads
        repeat(8) { rule.mainClock.advanceTimeBy(1_000); settle(60) }
        assertEquals("read again although nothing moves any more", last, reads)
    }

    @Test fun search_saysWhenAPageCouldNotBeRead() {
        val u = unit("Demo")
        u.answers["page"] = { p -> if ((p["id"] as JsonPrimitive).content.contains("audio")) throw Refused("busy") else Json.parseToJsonElement("""{"items":[{"type":"switch","id":"x","label":"Other","value":true}]}""") }
        start(); tap("Demo"); tap("Settings"); until("pages") { shows("Son") }
        rule.onAllNodes(hasSetTextAction()).onFirst().performTextInput("Loudness")
        until("search done") { u.count("page") >= 6 }
        settle(800)
        val said = context.getString(R.string.settings_nothing, "Loudness")
        assertFalse("the sound page could not be read, the app says '$said'", shows(said))
    }

    @Test fun search_withoutPages_endsWithAMessage() {
        val u = unit("Demo")
        u.answers["pages"] = { throw Refused("busy") }
        start(); tap("Demo"); tap("Settings"); until("pages asked") { u.count("pages") > 0 }
        settle(500)
        rule.onAllNodes(hasSetTextAction()).onFirst().performTextInput("Volume")
        settle(4_000)
        val wait = context.getString(R.string.settings_indexing)
        assertFalse("4 s later still '$wait', nothing is being read (page calls: ${u.count("page")})", shows(wait))
    }
}
