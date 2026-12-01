package com.acquirer.pos.modules.payment.domain.usecase

import com.acquirer.terminal.contract.Outcome

import com.acquirer.terminal.device.domain.repository.DeviceRepository
import com.acquirer.terminal.system.domain.entity.CoreServices

import com.acquirer.terminal.contract.emv.EmvDate
import com.acquirer.pos.modules.payment.domain.entity.BatchOutcome
import com.acquirer.terminal.contract.Failure
import com.acquirer.pos.modules.payment.terminal.domain.repository.TerminalRepository
import com.acquirer.pos.modules.payment.terminal.domain.usecase.TerminalReadiness
import com.acquirer.pos.modules.acquirer.data.datasource.AcquirerDatasource
import com.acquirer.pos.modules.acquirer.domain.entity.BatchSummary
import com.acquirer.pos.modules.acquirer.domain.entity.HostCall
import com.acquirer.pos.modules.payment.transaction.domain.entity.Operation
import com.acquirer.pos.modules.payment.transaction.data.datasource.OutboxDatasource
import com.acquirer.pos.modules.payment.transaction.data.datasource.TransactionDatasource
import com.acquirer.pos.modules.payment.transaction.domain.entity.TxState
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout

/**
 * Fecha o lote do dia (doc §11.3): vendas aprovadas do dia menos os cancelamentos confirmados.
 * Recusa se houver reversões ou confirmações pendentes.
 */
class CloseBatchUseCase(
    private val services: CoreServices,
    private val device: DeviceRepository,
    private val terminal: TerminalRepository,
    private val transactions: TransactionDatasource,
    private val outbox: OutboxDatasource,
    private val host: AcquirerDatasource,
) {
    suspend operator fun invoke(): BatchOutcome {
        TerminalReadiness.failureFor(terminal.current)?.let { return BatchOutcome.Refused(it) }
        if (outbox.pending().isNotEmpty()) return BatchOutcome.Refused(Failure.PendingSync)
        val today = services.clock.today()
        val all = transactions.all()
        // Vendas aprovadas do dia (inclusive as depois canceladas) menos os cancelamentos confirmados.
        // Itens do lote = vendas + cancelamentos.
        val sales = all.filter {
            it.operation == Operation.SALE && (it.state == TxState.CONFIRMED || it.state == TxState.VOIDED) &&
                dateOf(it.createdAtMillis) == today
        }
        val voids = all.filter {
            it.operation == Operation.VOID && it.state == TxState.CONFIRMED && dateOf(it.createdAtMillis) == today
        }
        val items = sales + voids
        val total = sales.sumOf { it.amount } - voids.sumOf { it.amount }
        val serial = when (val info = device.info()) {
            is Outcome.Ok -> info.value.serial
            is Outcome.Failed -> return BatchOutcome.Refused(Failure.Internal("DEVICE_INFO"))
        }
        val summary = BatchSummary(
            terminalSerial = serial,
            date = EmvDate.format(today),
            count = items.size,
            totalAmount = total,
            nsuFrom = items.minOfOrNull { it.nsu },
            nsuTo = items.maxOfOrNull { it.nsu },
        )
        val call = try {
            withTimeout(HOST_TIMEOUT_MILLIS) { host.closeBatch(summary) }
        } catch (e: TimeoutCancellationException) {
            HostCall.Unknown
        }
        return when (call) {
            is HostCall.Ok -> BatchOutcome.Closed(items.size, total, call.value.accepted, call.value.divergences)
            else -> BatchOutcome.Refused(Failure.HostUnavailable)
        }
    }

    private fun dateOf(millis: Long): LocalDate = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate()

    private companion object {
        const val HOST_TIMEOUT_MILLIS = 30_000L
    }
}
