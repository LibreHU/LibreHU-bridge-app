package org.librehu.bridge.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The pairing under way. It belongs to the app, not to a screen: turning the phone does not cut it (over Bluetooth, the
 * head unit's confirmation may take a minute).
 */
object Pairing {
    data class State(
        /** Name of the head unit being paired, null when none is. */
        val name: String? = null,
        /** To be confirmed on the head unit's screen. */
        val confirm: Boolean = false,
        val failed: Throwable? = null,
        /** Fingerprint of the head unit just paired, until its screen is opened. */
        val paired: String? = null,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()
    private var job: Job? = null

    fun start(
        name: String,
        confirm: Boolean,
        pair: suspend () -> HeadUnit,
    ) {
        job?.cancel()
        _state.value = State(name, confirm)
        job =
            scope.launch {
                attempt { pair() }
                    .onSuccess { _state.value = State(paired = it.fingerprint) }
                    .onFailure { _state.value = State(failed = it) }
            }
    }

    fun fail(e: Throwable) {
        _state.value = State(failed = e)
    }

    /** Gives up, or closes the last error; the head unit just paired is left to be opened. */
    fun clear() {
        job?.cancel()
        _state.value = State()
    }

    fun opened() = _state.update { it.copy(paired = null) }
}
