package com.acquirer.pos.modules.payment.transaction.domain.usecase

import com.acquirer.terminal.system.domain.entity.CoreServices

import com.acquirer.pos.modules.payment.transaction.domain.entity.TxTransitions
import com.acquirer.terminal.contract.TransactionId
import com.acquirer.pos.modules.acquirer.data.datasource.AcquirerDatasource
import com.acquirer.pos.modules.acquirer.domain.entity.HostCall
import com.acquirer.pos.modules.acquirer.domain.entity.ReversalRequest
import com.acquirer.pos.modules.payment.transaction.data.datasource.OutboxDatasource
import com.acquirer.pos.modules.payment.transaction.domain.entity.OutboxItem
import com.acquirer.pos.modules.payment.transaction.domain.entity.OutboxKind
import com.acquirer.pos.modules.payment.transaction.domain.entity.TransactionRecord
import com.acquirer.pos.modules.payment.transaction.data.datasource.TransactionDatasource
import com.acquirer.pos.modules.payment.transaction.domain.entity.TxState
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withTimeout

/** Resultado de uma rodada de envio da outbox. */
data class DrainReport(val sent: Int, val retried: Int, val deadLettered: Int, val skipped: Boolean)

/**
 * Drena a outbox (doc §11.2): reversões antes de confirmações, mais antigas primeiro.
 * Ok remove; Rejected vai para dead letter; NotSent/Unknown volta com backoff (teto 15 min).
 */
class DrainOutboxUseCase(
    private val services: CoreServices,
    private val outbox: OutboxDatasource,
    private val transactions: TransactionDatasource,
    private val host: AcquirerDatasource,
) {

    private val lock = Mutex()

    suspend fun enqueueReversal(id: TransactionId) {
        val now = services.clock.nowMillis()
        outbox.enqueue(OutboxItem(OutboxKind.REVERSAL, id, 0, now, now, null))
    }

    suspend fun enqueueConfirmation(id: TransactionId) {
        val now = services.clock.nowMillis()
        outbox.enqueue(OutboxItem(OutboxKind.CONFIRMATION, id, 0, now, now, null))
    }

    /** Reversão atrasada além do limite bloqueia novas vendas (PendingSync, doc §6.4). */
    suspend fun hasOverdueReversal(nowMillis: Long, maxAgeMillis: Long): Boolean =
        outbox.pending().any { it.kind == OutboxKind.REVERSAL && nowMillis - it.createdAtMillis > maxAgeMillis }

    suspend fun pendingCount(): Int = outbox.pending().size

    suspend fun drain(nowMillis: Long, batchSize: Int = DEFAULT_BATCH): DrainReport {
        if (!lock.tryLock()) return DrainReport(0, 0, 0, skipped = true)
        try {
            var sent = 0
            var retried = 0
            var dead = 0
            for (item in outbox.due(nowMillis, batchSize)) {
                when (process(item, nowMillis)) {
                    Step.SENT -> sent++
                    Step.RETRY -> retried++
                    Step.DEAD -> dead++
                }
            }
            return DrainReport(sent, retried, dead, skipped = false)
        } finally {
            lock.unlock()
        }
    }

    private enum class Step { SENT, RETRY, DEAD }

    private suspend fun process(item: OutboxItem, now: Long): Step {
        val record = transactions.get(item.transactionId)
            ?: run {
                outbox.remove(item.key)
                return Step.SENT
            }
        return when (item.kind) {
            OutboxKind.REVERSAL -> reverse(item, record, now)
            OutboxKind.CONFIRMATION -> confirm(item, record, now)
        }
    }

    private suspend fun reverse(item: OutboxItem, record: TransactionRecord, now: Long): Step {
        val call = withDeadline { host.reverse(
            ReversalRequest(record.id, record.nsu, record.hostNsu, record.amount, record.reason ?: "UNSPECIFIED"),
        ) }
        return when (call) {
            is HostCall.Ok -> {
                if (record.state == TxState.PENDING_REVERSAL) {
                    TxTransitions.check(record.state, TxState.REVERSED)
                    transactions.save(record.copy(state = TxState.REVERSED, updatedAtMillis = now))
                }
                outbox.remove(item.key)
                Step.SENT
            }
            is HostCall.Rejected -> {
                outbox.deadLetter(item, "REJECTED:${call.code}")
                Step.DEAD
            }
            HostCall.NotSent, HostCall.Unknown -> {
                retry(item, now, if (call == HostCall.NotSent) "NOT_SENT" else "UNKNOWN")
                Step.RETRY
            }
        }
    }

    private suspend fun confirm(item: OutboxItem, record: TransactionRecord, now: Long): Step {
        val call = withDeadline { host.confirm(record.id) }
        return when (call) {
            is HostCall.Ok -> {
                if (record.state == TxState.APPROVED) {
                    TxTransitions.check(record.state, TxState.CONFIRMED)
                    transactions.save(record.copy(state = TxState.CONFIRMED, updatedAtMillis = now))
                }
                outbox.remove(item.key)
                Step.SENT
            }
            is HostCall.Rejected -> {
                outbox.deadLetter(item, "REJECTED:${call.code}")
                Step.DEAD
            }
            HostCall.NotSent, HostCall.Unknown -> {
                retry(item, now, if (call == HostCall.NotSent) "NOT_SENT" else "UNKNOWN")
                Step.RETRY
            }
        }
    }

    private suspend fun retry(item: OutboxItem, now: Long, error: String) {
        val attempts = item.attempts + 1
        outbox.update(
            item.copy(
                attempts = attempts,
                nextAttemptAtMillis = now + backoffMillis(attempts),
                lastError = error,
            ),
        )
    }

    /** Timeout do host em um envio da outbox: estourou depois de sair, então é Unknown. */
    private suspend fun <T> withDeadline(block: suspend () -> HostCall<T>): HostCall<T> =
        try {
            withTimeout(HOST_TIMEOUT_MILLIS) { block() }
        } catch (e: TimeoutCancellationException) {
            HostCall.Unknown
        }

    companion object {
        const val DEFAULT_BATCH = 20
        const val HOST_TIMEOUT_MILLIS = 30_000L
        private const val BASE_BACKOFF_MILLIS = 5_000L
        private const val MAX_BACKOFF_MILLIS = 15 * 60_000L

        /** Backoff exponencial com teto de 15 min (doc §11.2). */
        fun backoffMillis(attempts: Int): Long {
            val exponent = minOf(attempts, 12)
            return minOf(BASE_BACKOFF_MILLIS shl exponent, MAX_BACKOFF_MILLIS)
        }
    }
}
