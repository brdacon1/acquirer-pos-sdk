package com.acquirer.pos.tests.modules.transaction

import com.acquirer.pos.tests.testing.*

import com.acquirer.pos.modules.payment.transaction.domain.entity.TxTransitions
import com.acquirer.pos.modules.payment.transaction.domain.entity.TxState
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Máquina de estados da transação (doc §6.1): só o caminho documentado é permitido. */
class TxTransitionsTest {

    @Test
    fun `state machine allows the documented path only`() {
        assertTrue(TxTransitions.canMove(TxState.STARTED, TxState.CARD_READ))
        assertTrue(TxTransitions.canMove(TxState.CARD_READ, TxState.SENT))
        assertTrue(TxTransitions.canMove(TxState.SENT, TxState.HOST_APPROVED))
        assertTrue(TxTransitions.canMove(TxState.HOST_APPROVED, TxState.APPROVED))
        assertTrue(TxTransitions.canMove(TxState.APPROVED, TxState.CONFIRMED))
        assertTrue(TxTransitions.canMove(TxState.PENDING_REVERSAL, TxState.REVERSED))

        assertFalse(TxTransitions.canMove(TxState.CONFIRMED, TxState.APPROVED))
        assertFalse(TxTransitions.canMove(TxState.REVERSED, TxState.CONFIRMED))
        assertFalse(TxTransitions.canMove(TxState.DECLINED, TxState.SENT))
        assertFailsWith<IllegalStateException> { TxTransitions.check(TxState.APPROVED, TxState.REVERSED) }
    }
}
