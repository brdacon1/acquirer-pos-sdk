package com.acquirer.pos.modules.payment.transaction.domain.usecase

import com.acquirer.terminal.system.domain.entity.CoreServices

import com.acquirer.pos.modules.payment.transaction.domain.usecase.DrainOutboxUseCase
import com.acquirer.pos.modules.payment.transaction.domain.entity.TxTransitions
import com.acquirer.pos.modules.payment.transaction.domain.entity.Operation
import com.acquirer.pos.modules.payment.transaction.domain.entity.TransactionRecord
import com.acquirer.pos.modules.payment.transaction.data.datasource.TransactionDatasource
import com.acquirer.pos.modules.payment.transaction.domain.entity.TxState

/** Resumo do que a recuperação fez ao iniciar (doc §6.4). */
data class RecoveryReport(val failedNotSent: Int, val reversalsScheduled: Int, val confirmationsScheduled: Int)

/**
 * Resolve transações interrompidas ao iniciar o terminal.
 *
 * | Estado encontrado                     | Ação                               |
 * |---------------------------------------|------------------------------------|
 * | STARTED, CARD_READ                    | FAILED (não foi ao host)           |
 * | SENT, HOST_APPROVED, PENDING_REVERSAL | reversão na outbox                 |
 * | APPROVED sem confirmação              | confirmação na outbox              |
 * | VOID em STARTED/SENT                  | FAILED (consultar o original)      |
 * | demais                                | nada                               |
 */
class RecoverTransactionsUseCase(
    private val services: CoreServices,
    private val transactions: TransactionDatasource,
    private val drainer: DrainOutboxUseCase,
) {

    suspend fun run(): RecoveryReport {
        val now = services.clock.nowMillis()
        var notSent = 0
        var reversals = 0
        var confirmations = 0

        for (tx in transactions.withStates(setOf(TxState.STARTED, TxState.CARD_READ))) {
            // Nada foi enviado ao host nestes estados, para venda e para cancelamento.
            move(tx, TxState.FAILED, "RECOVERED_NOT_SENT", now)
            notSent++
        }
        // Venda em voo vira PENDING_REVERSAL; a próxima passagem agenda a reversão (uma vez, pela chave).
        for (tx in transactions.withStates(setOf(TxState.SENT, TxState.HOST_APPROVED))) {
            when (tx.operation) {
                Operation.SALE -> move(tx, TxState.PENDING_REVERSAL, "RECOVERED_IN_FLIGHT", now)
                Operation.VOID -> move(tx, TxState.FAILED, "VOID_INTERRUPTED", now)
            }
        }
        for (tx in transactions.withStates(setOf(TxState.PENDING_REVERSAL))) {
            if (tx.operation == Operation.SALE) {
                drainer.enqueueReversal(tx.id)
                reversals++
            }
        }
        for (tx in transactions.withStates(setOf(TxState.APPROVED))) {
            drainer.enqueueConfirmation(tx.id)
            confirmations++
        }

        return RecoveryReport(notSent, reversals, confirmations)
    }

    private suspend fun move(tx: TransactionRecord, to: TxState, reason: String, now: Long) {
        TxTransitions.check(tx.state, to)
        transactions.save(tx.copy(state = to, reason = reason, updatedAtMillis = now))
    }
}
