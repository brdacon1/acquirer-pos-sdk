
package com.acquirer.pos.implementation

import com.acquirer.pos.modules.payment.domain.entity.SaleRequest
import com.acquirer.pos.modules.payment.domain.entity.VoidRequest
import com.acquirer.pos.sdk.AcquirerPos
import com.acquirer.pos.sdk.Printer
import com.acquirer.pos.sdk.BatchResult
import com.acquirer.pos.sdk.CancellationRequest
import com.acquirer.pos.sdk.Diagnostics
import com.acquirer.pos.sdk.InitResult
import com.acquirer.pos.sdk.PaymentRequest
import com.acquirer.pos.sdk.PaymentResult
import com.acquirer.pos.sdk.PaymentSession
import com.acquirer.pos.sdk.SdkError
import com.acquirer.pos.sdk.SdkState
import com.acquirer.pos.sdk.SyncResult
import com.acquirer.pos.sdk.TransactionId
import com.acquirer.pos.sdk.TransactionInfo
import com.acquirer.terminal.contract.TransactionId as CoreTransactionId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.StateFlow

/** Implementação da fachada: delega cada operação ao usecase do módulo certo. */
internal class DefaultAcquirerPos(private val modules: PosModules) : AcquirerPos {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Uma operação de pagamento ou sincronismo por vez. O estado BUSY vem daqui. */
    private val command = OperationCommand()

    override val printer: Printer = PrinterAdapter(modules.printer.repository)

    override val state: StateFlow<SdkState> =
        PublicStateFlow(modules.terminal.repository.snapshot, command.running)

    override suspend fun initialize(): InitResult = modules.terminal.initialize().toPublic()

    override fun startPayment(request: PaymentRequest): PaymentSession =
        PaymentSessionImpl(scope, { modules.kernel.cards.cancelWait() }) { hooks ->
            command.run({ PaymentResult.Failed(SdkError.Busy) }) {
                modules.payment.sale.sale(
                    SaleRequest(request.amount, request.type.toCore(), request.installments, request.externalReference),
                    hooks,
                ).toPublic()
            }
        }

    override fun startCancellation(request: CancellationRequest): PaymentSession =
        PaymentSessionImpl(scope, { modules.kernel.cards.cancelWait() }) {
            command.run({ PaymentResult.Failed(SdkError.Busy) }) {
                modules.payment.sale.voidSale(VoidRequest(request.transactionId.toCore())).toPublic()
            }
        }

    override suspend fun transactionStatus(id: TransactionId): TransactionInfo? =
        modules.transaction.getTransaction(id.toCore())?.toInfo()

    override suspend fun closeBatch(): BatchResult =
        command.run({ BatchResult.Refused(SdkError.Busy) }) { modules.payment.closeBatch.invoke().toPublic() }

    override suspend fun syncNow(): SyncResult =
        command.run({ modules.terminal.sync.busyReport().toPublic() }) { modules.terminal.sync().toPublic() }

    override suspend fun diagnostics(): Diagnostics = modules.terminal.diagnostics().toPublic()

    override suspend fun shutdown() = modules.terminal.shutdown()
}

/** Cria o SDK a partir das fontes de dados entregues pela distribuição. */
fun createAcquirerPos(dependencies: AcquirerPosDependencies): AcquirerPos = DefaultAcquirerPos(assemble(dependencies))
