package com.acquirer.pos.tests.modules.terminal

import com.acquirer.pos.tests.testing.*

import com.acquirer.terminal.contract.Failure
import com.acquirer.pos.modules.payment.terminal.domain.entity.CoreState
import com.acquirer.pos.modules.payment.terminal.domain.entity.TerminalSnapshot
import com.acquirer.pos.modules.payment.terminal.domain.usecase.TerminalReadiness
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Regra de prontidão: o que impede o terminal de operar, por estado. */
class TerminalReadinessTest {

    @Test
    fun `only a ready terminal can operate`() {
        assertEquals(Failure.NotInitialized, TerminalReadiness.failureFor(TerminalSnapshot(status = CoreState.NOT_INITIALIZED)))
        assertEquals(Failure.NotInitialized, TerminalReadiness.failureFor(TerminalSnapshot(status = CoreState.INITIALIZING)))
        assertEquals(
            Failure.TerminalBlocked("ROOT_DETECTED"),
            TerminalReadiness.failureFor(TerminalSnapshot(status = CoreState.BLOCKED, blockedReason = "ROOT_DETECTED")),
        )
        assertNull(TerminalReadiness.failureFor(TerminalSnapshot(status = CoreState.READY)))
    }
}
