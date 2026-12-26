package org.librehu.bridge

import android.app.Activity
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowToast
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class FilesTest : AppTest() {
    @Test fun files_changeOfTab_doesNotCutTheDownload() {
        val u = unit("Demo")
        val piece = ByteArray(65536) { 1 }
        u.answers["fs.read"] = { p ->
            Thread.sleep(150)
            val off = (p["offset"] as JsonPrimitive).longOrNull ?: 0
            buildJsonObject { put("data", android.util.Base64.encodeToString(piece, android.util.Base64.NO_WRAP)); put("size", 65536L * 20); put("eof", off >= 65536L * 19) }
        }
        start(); tap("Demo"); until("on") { shows("64 %") }
        tap("Files"); tap("photo.jpg")
        val uri = Uri.parse("content://test.docs/photo.jpg")
        val out = ByteArrayOutputStream()
        shadowOf(context.contentResolver).registerOutputStream(uri, out)
        val sh = shadowOf(activity())
        until("picker") { sh.peekNextStartedActivityForResult() != null }
        val req = sh.nextStartedActivityForResult
        app.onActivity { sh.receiveResult(req.intent, Activity.RESULT_OK, Intent().setData(uri)) }
        until("download begun") { out.size() > 0 }
        ShadowToast.reset()
        tap("Home")
        settle(6_000)
        println("download: ${out.size()} bytes of ${65536 * 20}, toast '${toast()}'")
        assertEquals("file cut, message: '${toast()}'", 65536 * 20, out.size())
    }

    @Test fun files_sameName_asksBeforeOverwriting() {
        val u = unit("Demo")
        u.answers["fs.write"] = { JsonPrimitive(true) }
        val uri = Uri.parse("content://test.pick/1")
        Robolectric.buildContentProvider(Pick::class.java).create("test.pick")
        shadowOf(context.contentResolver).registerInputStream(uri, ByteArrayInputStream(ByteArray(1000)))
        start(); tap("Demo"); until("on") { shows("64 %") }
        tap("Files"); until("list") { shows("photo.jpg") }
        tap(context.getString(R.string.files_upload))
        val sh = shadowOf(activity())
        until("picker") { sh.peekNextStartedActivityForResult() != null }
        val req = sh.nextStartedActivityForResult
        app.onActivity { sh.receiveResult(req.intent, Activity.RESULT_OK, Intent().setData(uri)) }
        settle(2_000)
        val w = u.calls.filter { it.first == "fs.write" }.map { (it.second["path"] as JsonPrimitive).content }
        println("upload of a name already there: writes $w")
        assertTrue("photo.jpg was there: written over without a question ($w)", w.isEmpty())
    }

    @Test fun files_back_goesToTheParentFolder() {
        val u = unit("Demo")
        start(); tap("Demo"); until("on") { shows("64 %") }
        tap("Files"); tap("Music")
        until("in Music") { shows("/sdcard/Music") }
        back()
        settle(800)
        assertTrue("Back left the head unit (last folder asked: ${u.calls.last { it.first == "fs.list" }.second})", shows("/sdcard") && !shows("/sdcard/Music"))
    }

    class Pick : ContentProvider() {
        override fun onCreate() = true
        override fun query(u: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor =
            MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)).apply { addRow(arrayOf<Any>("photo.jpg", 1000L)) }
        override fun getType(u: Uri) = "image/jpeg"
        override fun insert(u: Uri, v: ContentValues?): Uri? = null
        override fun delete(u: Uri, s: String?, a: Array<out String>?) = 0
        override fun update(u: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0
    }
}
