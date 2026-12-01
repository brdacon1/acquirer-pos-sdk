package com.acquirer.pos.implementation

import com.acquirer.pos.modules.payment.PaymentModule
import com.acquirer.terminal.system.domain.entity.CoreServices
import com.acquirer.pos.modules.payment.terminal.TerminalModule
import com.acquirer.pos.modules.payment.transaction.TransactionModule
import com.acquirer.pos.sdk.SdkInfo
import com.acquirer.terminal.contract.security.SecureLogger
import com.acquirer.terminal.device.DeviceBinds
import com.acquirer.terminal.device.KernelBinds
import com.acquirer.terminal.device.PrinterBinds
import com.acquirer.pos.modules.acquirer.data.datasource.AcquirerDatasource

/** Os módulos montados. Existe só dentro da implementação: quem consome o SDK nunca os vê. */
internal data class PosModules(
    val services: CoreServices,
    val device: DeviceBinds,
    val printer: PrinterBinds,
    val kernel: KernelBinds,
    val acquirer: AcquirerDatasource,
    val transaction: TransactionModule,
    val terminal: TerminalModule,
    val payment: PaymentModule,
)

/** Monta os módulos a partir das fontes de dados entregues pela distribuição. */
internal fun assemble(d: AcquirerPosDependencies): PosModules {
    val services = CoreServices(
        clock = d.system,
        ids = d.system,
        logger = SecureLogger(sink = { d.system.log(it) }, nowMillis = { d.system.nowMillis() }),
        sdkVersion = SdkInfo.VERSION,
    )
    val device = DeviceBinds(d.device)
    val printer = PrinterBinds(d.printer)
    val kernel = KernelBinds(d.kernel, device)
    val transaction = TransactionModule(d.transactions, d.outbox, d.acquirer, services)
    val terminal = TerminalModule(d.terminal, d.acquirer, device, kernel, services, transaction)
    val payment = PaymentModule(services, device, kernel, d.acquirer, transaction, terminal)
    return PosModules(services, device, printer, kernel, d.acquirer, transaction, terminal, payment)
}
