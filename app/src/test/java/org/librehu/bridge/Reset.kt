package org.librehu.bridge

import org.librehu.bridge.data.BridgeClient
import org.librehu.bridge.data.InternetShare
import org.librehu.bridge.data.Notices
import org.librehu.bridge.data.Pairing
import org.librehu.bridge.data.Transfers
import org.librehu.bridge.data.UnitData
import org.librehu.bridge.data.Units

/** The app's process-wide state, back to a fresh start (Robolectric keeps the classes between tests). */
object Reset {
    fun all() {
        for (c in listOf(BridgeClient::class.java, Units::class.java, Transfers::class.java, InternetShare::class.java)) c.getDeclaredField("instance").apply { isAccessible = true }.set(null, null)
        (UnitData::class.java.getDeclaredField("all").apply { isAccessible = true }.get(null) as MutableMap<*, *>).clear()
        Notices.clear()
        Pairing.clear()
        FakeKeyStore.install()
    }
}
