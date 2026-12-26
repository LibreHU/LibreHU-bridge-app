package org.librehu.bridge.data

import android.content.Context
import org.librehu.bridge.R
import java.io.IOException

/** What went wrong, in terms the person can act on ([text], 20 languages); the head unit answers in English only. */
enum class LinkError(
    val text: Int,
) {
    UNREACHABLE(R.string.err_unreachable),
    BLUETOOTH_OFF(R.string.err_bluetooth_off),
    BLUETOOTH(R.string.err_bluetooth),
    NOT_LIBREHU(R.string.err_other_unit),
    PAIR_AGAIN(R.string.err_pair_again),
    QR_EXPIRED(R.string.err_qr_expired),
    REFUSED(R.string.err_refused),
    LOST(R.string.err_lost),
    NO_ANSWER(R.string.err_no_answer),
    NOT_CONNECTED(R.string.err_not_connected),
    OLD_SERVICE(R.string.err_old_service),
    APP_SILENT(R.string.err_app_silent),
    ROOT(R.string.err_root),
    FILE(R.string.err_file),
    BAD_VALUE(R.string.err_bad_value),
    FAILED(R.string.err_failed),

    /** Said by the head unit in words of its own: shown as they are. */
    OTHER(0),
    ;

    /** Trying again alone does not help: this phone was forgotten by the head unit. */
    val final get() = this == PAIR_AGAIN

    /** Pairing again solves it: forgotten phone, or head unit reset (new key). */
    val pairAgain get() = this == PAIR_AGAIN || this == NOT_LIBREHU

    companion object {
        /** The kind of an error text of LibreHU-service (BridgeServer, BridgeTools) or of the channel. */
        fun of(message: String?): LinkError {
            val m = message?.trim().orEmpty()
            return when {
                m.isEmpty() -> FAILED
                m.startsWith("unknown phone") || m == "bad credential" -> PAIR_AGAIN
                m.contains("QR code") -> QR_EXPIRED
                m == "this is not the paired head unit" || m == "bad signature" -> NOT_LIBREHU
                m.startsWith("refused") -> REFUSED
                m.startsWith("unknown method") || m == "unknown log" || m == "unknown mode" -> OLD_SERVICE
                m.endsWith("does not answer") || m == "no page" || m == "no item" -> APP_SILENT
                m == "root needed" || m.startsWith("outside the storage") -> ROOT
                m == "bad path" || FILE_VERBS.any { m.startsWith("cannot $it ") } -> FILE
                m == "bad setting" || m == "namespace" || m == "unknown key" -> BAD_VALUE
                m == "frame not authentic" || m == "not a JSON object" -> LOST
                else -> OTHER
            }
        }

        private val FILE_VERBS = listOf("read", "write", "delete", "create", "rename", "list", "open")
    }
}

/** An error of the link or of a request, with its kind. */
class LinkException(
    val error: LinkError,
    message: String? = null,
) : IOException(message ?: error.name)

/** What to show for this error, in the phone's language. */
fun Throwable.explain(context: Context): String {
    val error = (this as? LinkException)?.error ?: LinkError.of(message)
    return if (error.text != 0) context.getString(error.text) else message ?: context.getString(R.string.err_failed)
}

/** [runCatching] for suspending calls: leaving the screen (a cancellation) stays a cancellation, not an error to show. */
inline fun <T> attempt(block: () -> T): Result<T> =
    try {
        Result.success(block())
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }
