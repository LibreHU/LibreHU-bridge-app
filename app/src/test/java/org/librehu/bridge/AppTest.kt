package org.librehu.bridge

import android.content.Context
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.runner.RunWith
import org.librehu.bridge.data.Units
import org.librehu.bridge.ui.MainActivity
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

/** The app with a head unit made for the test. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "en-w411dp-h2400dp-port-mdpi")
abstract class AppTest {
    @get:Rule val rule = createEmptyComposeRule()

    protected val context: Context = ApplicationProvider.getApplicationContext()
    protected val open = ArrayList<AutoCloseable>()
    protected lateinit var app: ActivityScenario<MainActivity>

    @Before fun fresh() = Reset.all()

    @After fun end() = open.reversed().forEach { runCatching { it.close() } }

    protected fun unit(name: String, delay: Long = 0, root: Boolean = true) =
        FakeUnit(name, delay).also { open += it; Sample.fill(it, root); Units.get(context).save(it.headUnit()) }

    protected fun start() {
        app = ActivityScenario.launch(MainActivity::class.java).also { open += it }
    }

    protected fun until(what: String, ms: Long = 8_000, c: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            rule.waitForIdle()
            if (c()) return
            Thread.sleep(30)
        }
        throw AssertionError("not in $ms ms: $what")
    }

    protected fun settle(ms: Long) {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) { rule.waitForIdle(); Thread.sleep(30) }
    }

    protected fun shows(t: String) = rule.onAllNodes(hasText(t, substring = true)).fetchSemanticsNodes().isNotEmpty()

    protected fun tap(t: String) {
        until("« $t » to tap") { rule.onAllNodes(hasText(t, substring = true) and hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
        rule.onAllNodes(hasText(t, substring = true) and hasClickAction()).onFirst().performClick()
        rule.waitForIdle()
    }

    protected fun activity(): MainActivity { lateinit var a: MainActivity; app.onActivity { a = it }; return a }

    protected fun toast(): String = if (ShadowToast.getLatestToast() == null) "" else ShadowToast.getTextOfLatestToast().orEmpty()

    protected fun back() { app.onActivity { it.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle() }
}
