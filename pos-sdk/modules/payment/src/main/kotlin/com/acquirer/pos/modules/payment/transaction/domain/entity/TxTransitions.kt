package com.acquirer.pos.modules.payment.transaction.domain.entity

import com.acquirer.pos.modules.payment.transaction.domain.entity.TxState

/** Transições permitidas da máquina de estados (doc §6.1). Qualquer outra é bug. */
object TxTransitions {
    private val allowed: Map<TxState, Set<TxState>> = mapOf(
        // STARTED -> SENT é exclusivo do VOID (cancelamento não lê cartão). A venda passa por CARD_READ.
        TxState.STARTED to setOf(TxState.CARD_READ, TxState.SENT, TxState.FAILED),
        TxState.CARD_READ to setOf(TxState.SENT, TxState.DECLINED, TxState.FAILED),
        TxState.SENT to setOf(
            TxState.HOST_APPROVED,
            TxState.DECLINED,
            TxState.PENDING_REVERSAL,
            TxState.FAILED,
            TxState.CONFIRMED, // operação VOID aprovada pelo host
        ),
        TxState.HOST_APPROVED to setOf(TxState.APPROVED, TxState.PENDING_REVERSAL),
        TxState.APPROVED to setOf(TxState.CONFIRMED),
        TxState.CONFIRMED to setOf(TxState.VOIDED),
        TxState.PENDING_REVERSAL to setOf(TxState.REVERSED),
    )

    fun canMove(from: TxState, to: TxState): Boolean = allowed[from]?.contains(to) == true

    fun check(from: TxState, to: TxState) {
        check(canMove(from, to)) { "transição inválida: $from -> $to" }
    }
}
