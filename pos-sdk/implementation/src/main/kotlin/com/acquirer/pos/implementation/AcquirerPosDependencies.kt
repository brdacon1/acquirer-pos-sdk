package com.acquirer.pos.implementation

import com.acquirer.pos.modules.acquirer.data.datasource.AcquirerDatasource
import com.acquirer.pos.modules.payment.transaction.data.datasource.OutboxDatasource
import com.acquirer.pos.modules.payment.terminal.data.datasource.TerminalDatasource
import com.acquirer.pos.modules.payment.transaction.data.datasource.TransactionDatasource
import com.acquirer.terminal.contract.device.DeviceDatasource
import com.acquirer.terminal.contract.device.PrinterDatasource
import com.acquirer.terminal.contract.kernel.KernelDatasource
import com.acquirer.terminal.contract.system.SystemDatasource

/**
 * Fontes de dados que a distribuição entrega ao SDK: o terminal (fabricante ou simulado) e o pagamento
 * (backend, storage). O app não monta isto: quem monta é a distribuição (ex.: `pos-sdk:mock-data`).
 */
data class AcquirerPosDependencies(
    val device: DeviceDatasource,
    val printer: PrinterDatasource,
    val kernel: KernelDatasource,
    val system: SystemDatasource,
    val acquirer: AcquirerDatasource,
    val transactions: TransactionDatasource,
    val outbox: OutboxDatasource,
    val terminal: TerminalDatasource,
)
