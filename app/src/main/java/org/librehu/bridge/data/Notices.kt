package org.librehu.bridge.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The last thing that failed (an app that did not start, a file not copied…), shown on the head unit's screen until it
 * is closed: a toast is gone before it is read. What worked is a toast.
 */
object Notices {
    private val _error = MutableStateFlow<Throwable?>(null)
    val error: StateFlow<Throwable?> = _error.asStateFlow()

    fun failed(e: Throwable) {
        _error.value = e
    }

    fun clear() {
        _error.value = null
    }
}
