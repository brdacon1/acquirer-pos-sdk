package com.acquirer.pos.modules.payment.transaction.data.datasource

import com.acquirer.pos.modules.payment.transaction.data.datasource.TransactionDatasource

import com.acquirer.pos.modules.payment.transaction.domain.entity.TransactionRecord
import com.acquirer.pos.modules.payment.transaction.domain.entity.TxState
import com.acquirer.terminal.contract.TransactionId
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** Simulação em memória. Não sobrevive a reinício. */
class InMemoryTransactionDatasource : TransactionDatasource {
    private val records = ConcurrentHashMap<TransactionId, TransactionRecord>()
    private val nsu = AtomicInteger(0)

    override suspend fun save(record: TransactionRecord) {
        records[record.id] = record
    }
    override suspend fun get(id: TransactionId): TransactionRecord? = records[id]
    override suspend fun nextNsu(): Int = nsu.incrementAndGet()
    override suspend fun withStates(states: Set<TxState>): List<TransactionRecord> =
        records.values.filter { it.state in states }.sortedBy { it.createdAtMillis }
    override suspend fun all(): List<TransactionRecord> = records.values.sortedBy { it.createdAtMillis }
}
