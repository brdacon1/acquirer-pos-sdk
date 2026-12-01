package com.acquirer.pos.modules.payment.transaction.domain.usecase

import com.acquirer.terminal.contract.TransactionId
import com.acquirer.pos.modules.payment.transaction.domain.entity.TransactionRecord
import com.acquirer.pos.modules.payment.transaction.data.datasource.TransactionDatasource

/** Consulta o registro de uma transação. Leitura pura. */
class GetTransactionUseCase(private val transactions: TransactionDatasource) {
    suspend operator fun invoke(id: TransactionId): TransactionRecord? = transactions.get(id)
}
