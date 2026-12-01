package com.acquirer.pos.modules.payment.transaction

import com.acquirer.pos.modules.acquirer.data.datasource.AcquirerDatasource
import com.acquirer.terminal.system.domain.entity.CoreServices
import com.acquirer.pos.modules.payment.transaction.data.datasource.OutboxDatasource
import com.acquirer.pos.modules.payment.transaction.data.datasource.TransactionDatasource
import com.acquirer.pos.modules.payment.transaction.domain.usecase.DrainOutboxUseCase
import com.acquirer.pos.modules.payment.transaction.domain.usecase.GetTransactionUseCase
import com.acquirer.pos.modules.payment.transaction.domain.usecase.RecoverTransactionsUseCase

/** Transações: registros, máquina de estados, outbox e recuperação. Os datasources entram direto, sem repositório de passagem. */
class TransactionModule(
    val transactions: TransactionDatasource,
    val outbox: OutboxDatasource,
    acquirer: AcquirerDatasource,
    services: CoreServices,
) {
    val drainer: DrainOutboxUseCase by lazy { DrainOutboxUseCase(services, outbox, transactions, acquirer) }
    val recovery: RecoverTransactionsUseCase by lazy { RecoverTransactionsUseCase(services, transactions, drainer) }
    val getTransaction: GetTransactionUseCase by lazy { GetTransactionUseCase(transactions) }
}
