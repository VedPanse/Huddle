package com.kotlinfoundation.koko.example

import com.kotlinfoundation.koko.data.BackgroundExecutor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Demonstrates how to test a `suspend` function whose async behavior is parameterized
 * by a [kotlin.coroutines.CoroutineContext]. Inject a `StandardTestDispatcher` tied to
 * the surrounding `runTest` scheduler so dispatching is deterministic.
 *
 * Error reporting is injected so failures can be verified without a global Koin context.
 */
class BackgroundExecutorTest {
    @Test
    fun `failure is reported and returned without requiring application startup`() =
        runTest {
            val reports = mutableListOf<Exception>()
            val executor = BackgroundExecutor(StandardTestDispatcher(testScheduler), reports::add)
            val error = IllegalArgumentException("Invalid drawing")
            val result = executor.execute<Unit> { throw error }

            assertSame(error, result.exceptionOrNull())
            assertEquals(1, reports.size)
            assertSame(error, reports.single())
        }

    @Test
    fun `cancellation propagates without being reported as a failure`() =
        runTest {
            val reports = mutableListOf<Exception>()
            val executor = BackgroundExecutor(StandardTestDispatcher(testScheduler), reports::add)

            assertFailsWith<CancellationException> {
                executor.execute<Unit> { throw CancellationException("Leaving room") }
            }
            assertTrue(reports.isEmpty())
        }

    @Test
    fun `execute returns success result from happy-path block`() =
        runTest {
            val executor = BackgroundExecutor(StandardTestDispatcher(testScheduler))

            val result = executor.execute { Result.success(42) }

            assertTrue(result.isSuccess)
            assertEquals(42, result.getOrNull())
        }
}
