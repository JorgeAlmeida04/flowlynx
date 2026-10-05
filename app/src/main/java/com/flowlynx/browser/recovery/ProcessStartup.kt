package com.flowlynx.browser.recovery

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeout

/** Process-owned attempt. Waiters only observe; canceling one cannot cancel recovery. */
class ProcessStartup(
    private val scope: CoroutineScope,
    private val timeoutMillis: Long = 15_000L,
    private val recover: suspend () -> Unit,
) {
    sealed interface State {
        data object NotStarted : State
        data class InFlight(val attempt: Int) : State
        data object Completed : State
        // Outcome codes carry no exception messages or browsing payloads.
        data class Failed(val attempt: Int, val timedOut: Boolean) : State
    }

    private val mutableState = MutableStateFlow<State>(State.NotStarted)
    val state: StateFlow<State> = mutableState.asStateFlow()
    private var shared: Deferred<State>? = null
    private var attempt = 0

    suspend fun awaitReady(): State = operation(retry = false).await()
    suspend fun retry(): State = operation(retry = true).await()

    @Synchronized
    private fun operation(retry: Boolean): Deferred<State> {
        val previous = shared
        // Failed attempts are reusable results until an explicit retry. The
        // deferred must finish (including cancellation cleanup) before retry.
        if (previous != null && (!retry || !previous.isCompleted ||
                mutableState.value !is State.Failed)) return previous
        val number = ++attempt
        mutableState.value = State.InFlight(number)
        val next = scope.async(start = CoroutineStart.LAZY) {
            val outcome = try {
                withTimeout(timeoutMillis) { recover() }
                State.Completed
            } catch (e: Exception) {
                if (e is CancellationException && e !is TimeoutCancellationException) throw e
                State.Failed(number, e is TimeoutCancellationException)
            }
            mutableState.value = outcome
            outcome
        }
        shared = next
        next.start()
        return next
    }
}
