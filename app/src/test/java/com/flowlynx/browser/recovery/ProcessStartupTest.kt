package com.flowlynx.browser.recovery

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class ProcessStartupTest {
    @Test fun overlapAndCompletedReuseShareOneResult(): Unit = runBlocking {
        val owner = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val entered = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val count = AtomicInteger()
            val startup = ProcessStartup(owner) { count.incrementAndGet(); entered.complete(Unit); release.await() }
            assertEquals(ProcessStartup.State.NotStarted, startup.state.value)
            val first = async { startup.awaitReady() }
            entered.await()
            assertTrue(startup.state.value is ProcessStartup.State.InFlight)
            val second = async { startup.awaitReady() }
            release.complete(Unit)
            assertSame(ProcessStartup.State.Completed, first.await())
            assertSame(ProcessStartup.State.Completed, second.await())
            assertSame(ProcessStartup.State.Completed, startup.awaitReady())
            assertSame(ProcessStartup.State.Completed, startup.retry())
            assertEquals(1, count.get())
        } finally { owner.cancel() }
    }

    @Test fun canceledWaiterDoesNotCancelProcessAttempt(): Unit = runBlocking {
        val owner = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val entered = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
            val startup = ProcessStartup(owner) { entered.complete(Unit); release.await() }
            val oldActivity = async { startup.awaitReady() }
            entered.await(); oldActivity.cancelAndJoin()
            assertTrue(startup.state.value is ProcessStartup.State.InFlight)
            val replacement = async { startup.awaitReady() }
            release.complete(Unit)
            assertSame(ProcessStartup.State.Completed, replacement.await())
        } finally { owner.cancel() }
    }

    @Test fun failureRequiresExplicitRetryAndConcurrentRetrySharesOneAttempt(): Unit = runBlocking {
        val owner = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val count = AtomicInteger(); val release = CompletableDeferred<Unit>(); val entered = CompletableDeferred<Unit>()
            val startup = ProcessStartup(owner) {
                if (count.incrementAndGet() == 1) error("storage unavailable")
                entered.complete(Unit); release.await()
            }
            val failure = startup.awaitReady()
            assertEquals(ProcessStartup.State.Failed(1, false), failure)
            assertSame(failure, startup.awaitReady())
            assertEquals(1, count.get())
            val first = async { startup.retry() }
            entered.await()
            val second = async { startup.retry() }
            val observer = async { startup.awaitReady() }
            release.complete(Unit)
            assertSame(ProcessStartup.State.Completed, first.await())
            assertSame(ProcessStartup.State.Completed, second.await())
            assertSame(ProcessStartup.State.Completed, observer.await())
            assertEquals(2, count.get())
        } finally { owner.cancel() }
    }

    @Test fun timeoutSettlesCanceledWorkBeforeRetry(): Unit = runBlocking {
        val owner = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val count = AtomicInteger(); val settled = CompletableDeferred<Unit>()
            val startup = ProcessStartup(owner, timeoutMillis = 40) {
                if (count.incrementAndGet() == 1) {
                    try { delay(10_000) } finally { settled.complete(Unit) }
                } else assertTrue(settled.isCompleted)
            }
            assertEquals(ProcessStartup.State.Failed(1, true), startup.awaitReady())
            assertTrue(settled.isCompleted)
            assertSame(ProcessStartup.State.Completed, startup.retry())
            assertEquals(2, count.get())
        } finally { owner.cancel() }
    }

    @Test fun retryWhileAttemptInFlightDoesNotStartAnother(): Unit = runBlocking {
        val owner = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val count = AtomicInteger(); val entered = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
            val startup = ProcessStartup(owner) { count.incrementAndGet(); entered.complete(Unit); release.await(); error("failed") }
            val first = async { startup.awaitReady() }; entered.await()
            val retry = async { startup.retry() }; yield(); release.complete(Unit)
            assertEquals(ProcessStartup.State.Failed(1, false), first.await())
            assertEquals(first.await(), retry.await())
            assertEquals(1, count.get())
        } finally { owner.cancel() }
    }
}
