package com.acquirer.pos.modules.payment

import com.acquirer.pos.modules.acquirer.data.datasource.AcquirerDatasource
import com.acquirer.terminal.system.domain.entity.CoreServices
import com.acquirer.pos.modules.payment.domain.usecase.CloseBatchUseCase
import com.acquirer.pos.modules.payment.domain.usecase.SaleUseCase
import com.acquirer.pos.modules.payment.terminal.TerminalModule
import com.acquirer.pos.modules.payment.transaction.TransactionModule
import com.acquirer.terminal.device.DeviceBinds
import com.acquirer.terminal.device.KernelBinds

/** Pagamento: venda, cancelamento e fechamento de lote. Orquestra os módulos de transação e terminal. */
class PaymentModule(
    services: CoreServices,
    device: DeviceBinds,
    kernel: KernelBinds,
    acquirer: AcquirerDatasource,
    transaction: TransactionModule,
    terminal: TerminalModule,
) {
    val sale: SaleUseCase by lazy {
        SaleUseCase(
            services, terminal.repository, device.repository, transaction.transactions,
            acquirer, kernel.cards, transaction.drainer,
        )
    }
    val closeBatch: CloseBatchUseCase by lazy {
        CloseBatchUseCase(
            services, device.repository, terminal.repository, transaction.transactions,
            transaction.outbox, acquirer,
        )
    }
}
