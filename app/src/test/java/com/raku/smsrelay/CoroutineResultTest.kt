package com.raku.smsrelay

import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test

class CoroutineResultTest {
    @Test
    fun supersedingRefreshesDoNotPublishFailuresOrResults() = runBlocking {
        val published = mutableListOf<Result<Int>>()
        for (refreshCount in 1..32) {
            repeat(refreshCount) {
                val superseded = launch(start = CoroutineStart.UNDISPATCHED) {
                    published += runCatchingCancellable<Int> { awaitCancellation() }
                }
                superseded.cancelAndJoin()
            }
            launch { published += runCatchingCancellable { refreshCount } }.join()

            assertEquals((1..refreshCount).map { Result.success(it) }, published)
        }
    }

    @Test
    fun cancellationPropagatesInsteadOfBecomingAnApplicationFailure() {
        val cancellation = CancellationException("refresh superseded")

        val thrown = assertThrows(CancellationException::class.java) {
            runCatchingCancellable<Unit> { throw cancellation }
        }

        assertSame(cancellation, thrown)
    }

    @Test
    fun ordinaryFailuresRemainAvailableToUserFacingErrorHandling() {
        val result = runCatchingCancellable<Unit> { error("provider failed") }

        assertEquals("provider failed", result.exceptionOrNull()?.message)
    }
}
