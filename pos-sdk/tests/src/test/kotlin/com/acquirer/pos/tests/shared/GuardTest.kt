package com.acquirer.pos.tests.shared

import com.acquirer.terminal.contract.FailureReason
import com.acquirer.terminal.contract.Outcome
import com.acquirer.terminal.contract.flatten
import com.acquirer.terminal.contract.guard
import com.acquirer.terminal.contract.guardSync
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

/** O repositório transforma exceção do datasource em falha, sem engolir cancelamento (equivale ao Result do Flutter). */
class GuardTest {

    @Test
    fun `value from the datasource becomes Ok`() = runBlocking {
        assertEquals(Outcome.Ok(7), guard { 7 })
    }

    @Test
    fun `exception from the datasource becomes Failed with the exception name`() = runBlocking {
        val result = guard<Int> { throw IllegalStateException("leitor desconectado") }
        val failed = assertIs<Outcome.Failed>(result)
        assertEquals(FailureReason.Vendor("IllegalStateException"), failed.reason)
    }

    @Test
    fun `synchronous exception becomes Failed too`() {
        val result = guardSync<Int> { throw IllegalArgumentException("x") }
        assertEquals(FailureReason.Vendor("IllegalArgumentException"), assertIs<Outcome.Failed>(result).reason)
    }

    @Test
    fun `cancellation is never swallowed`() {
        runBlocking {
            assertFailsWith<CancellationException> {
                guard<Int> { throw CancellationException("cancelado pelo app") }
            }
        }
    }

    @Test
    fun `flatten keeps the inner outcome`() {
        val wrapped: Outcome<Outcome<Int>> = Outcome.Ok(Outcome.Failed(FailureReason.CardRemoved))
        assertEquals(Outcome.Failed(FailureReason.CardRemoved), wrapped.flatten())
    }
}
