package org.librehu.bridge.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.widget.Toast
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.librehu.bridge.R
import org.librehu.bridge.data.Remote.obj
import org.librehu.bridge.data.Remote.str
import java.io.IOException

/** A copy under way. */
data class Transfer(
    val name: String,
    val upload: Boolean,
    val done: Long = 0,
    /** -1 or 0: not known. */
    val total: Long = -1,
) {
    val fraction: Float? get() = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else null
}

/**
 * Copies between the phone and the head unit, one at a time. They belong to the app, not to a screen: changing tab,
 * turning the phone or leaving the head unit's screen does not cut them, and the link is kept for them.
 */
class Transfers private constructor(
    context: Context,
) {
    private val app = context.applicationContext
    private val client = BridgeClient.get(app)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private val _current = MutableStateFlow<Transfer?>(null)
    val current: StateFlow<Transfer?> = _current.asStateFlow()

    /** Counts the copies to the head unit that ended: the folder shown is read again. */
    private val _sent = MutableStateFlow(0)
    val sent: StateFlow<Int> = _sent.asStateFlow()

    /** Kind of the log the head unit is writing, then its path once written (to be saved on the phone). */
    private val _writing = MutableStateFlow<String?>(null)
    val writing: StateFlow<String?> = _writing.asStateFlow()
    private val _log = MutableStateFlow<String?>(null)
    val log: StateFlow<String?> = _log.asStateFlow()

    /** Saves the head unit's [path] into [to], a document the person just created; removed when the copy fails. */
    fun download(
        path: String,
        to: Uri,
        done: Int = R.string.files_downloaded,
    ) {
        val name = path.substringAfterLast('/')
        start(Transfer(name, false), done) {
            try {
                (app.contentResolver.openOutputStream(to) ?: throw IOException("no document")).use { out -> Remote.download(client, path, out, ::progress) }
            } catch (e: Exception) {
                withContext(NonCancellable) { runCatching { DocumentsContract.deleteDocument(app.contentResolver, to) } }
                throw e
            }
        }
    }

    /** Sends the phone's [from] ([size] bytes, -1 unknown) to [path] on the head unit. */
    fun upload(
        from: Uri,
        size: Long,
        path: String,
    ) = start(Transfer(path.substringAfterLast('/'), true, total = size), R.string.files_uploaded) {
        try {
            (app.contentResolver.openInputStream(from) ?: throw IOException("no document")).use { Remote.upload(client, it, size, path, ::progress) }
        } finally {
            _sent.update { it + 1 }
        }
    }

    /** Asks the head unit for a log; [log] is its path once written. */
    fun writeLog(kind: String) {
        if (_writing.value != null) return
        _writing.value = kind
        scope.launch {
            attempt { client.holding { Remote.simple(client, "logs", "kind" to kind, timeoutMs = 150_000).obj().str("path") } }
                .onSuccess { _log.value = it }
                .onFailure { Notices.failed(it) }
            _writing.value = null
        }
    }

    /** The log's document was asked for (or refused). */
    fun logTaken() {
        _log.value = null
    }

    fun cancel() {
        job?.cancel()
    }

    private fun progress(
        done: Long,
        total: Long,
    ) = _current.update { it?.copy(done = done, total = total) }

    @Synchronized
    private fun start(
        t: Transfer,
        doneText: Int,
        copy: suspend () -> Unit,
    ) {
        if (_current.value != null) return
        _current.value = t
        val unit = (client.state.value as? LinkState.Connected)?.unit
        job =
            scope.launch {
                // Connects again after a loss, even when no screen of the app is shown.
                val link = launch { unit?.let { client.keep(it, steal = false) } }
                val text =
                    try {
                        copy()
                        app.getString(doneText, t.name)
                    } catch (_: CancellationException) {
                        app.getString(R.string.files_cancelled, t.name)
                    } catch (e: Exception) {
                        Notices.failed(e)
                        null
                    }
                link.cancel()
                _current.value = null
                if (text != null) withContext(NonCancellable + Dispatchers.Main) { Toast.makeText(app, text, Toast.LENGTH_LONG).show() }
            }
    }

    companion object {
        @Volatile
        private var instance: Transfers? = null

        fun get(context: Context): Transfers = instance ?: synchronized(this) { instance ?: Transfers(context).also { instance = it } }
    }
}
