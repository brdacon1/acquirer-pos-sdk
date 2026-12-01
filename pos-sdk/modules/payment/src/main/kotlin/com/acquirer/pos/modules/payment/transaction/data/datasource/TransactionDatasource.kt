package com.acquirer.pos.modules.payment.transaction.data.datasource

import com.acquirer.pos.modules.payment.transaction.domain.entity.TransactionRecord
import com.acquirer.pos.modules.payment.transaction.domain.entity.TxState
import com.acquirer.terminal.contract.TransactionId

/** Armazenamento local de transações. Produção: banco criptografado. Simulação: [InMemoryTransactionDatasource]. */
interface TransactionDatasource {
    suspend fun save(record: TransactionRecord)
    suspend fun get(id: TransactionId): TransactionRecord?
    suspend fun nextNsu(): Int
    suspend fun withStates(states: Set<TxState>): List<TransactionRecord>
    suspend fun all(): List<TransactionRecord>
}
