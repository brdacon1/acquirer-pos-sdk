package com.acquirer.pos.modules.payment.terminal.domain.usecase

import com.acquirer.terminal.contract.Outcome

import com.acquirer.pos.modules.payment.terminal.data.model.loadEmvTables

import com.acquirer.terminal.device.domain.repository.DeviceRepository
import com.acquirer.terminal.system.domain.entity.CoreServices

import com.acquirer.pos.modules.payment.transaction.domain.usecase.DrainOutboxUseCase
import com.acquirer.pos.modules.payment.transaction.domain.usecase.DrainReport
import com.acquirer.terminal.device.domain.repository.CardRepository
import com.acquirer.pos.modules.payment.terminal.domain.entity.CoreState
import com.acquirer.pos.modules.payment.terminal.domain.entity.SyncReport
import com.acquirer.pos.modules.payment.terminal.domain.repository.TerminalRemoteRepository
import com.acquirer.pos.modules.payment.terminal.domain.repository.TerminalRepository

/**
 * Sincronismo: envia a outbox e atualiza configuração e tabelas.
 * A exclusão com pagamentos é da fachada (o sincronismo não roda durante uma operação).
 */
class SyncTerminalUseCase(
    private val services: CoreServices,
    private val device: DeviceRepository,
    private val terminal: TerminalRepository,
    private val remote: TerminalRemoteRepository,
    private val cards: CardRepository,
    private val drainer: DrainOutboxUseCase,
) {
    suspend operator fun invoke(): SyncReport {
        val start = terminal.current
        if (start.status == CoreState.BLOCKED || start.config == null) return report(skipped = true, warnings = listOf("NOT_READY"))
        val drained = drainer.drain(services.clock.nowMillis())

        val serial = when (val info = device.info()) {
            is Outcome.Ok -> info.value.serial
            is Outcome.Failed -> return report(skipped = true, warnings = listOf("DEVICE_INFO_UNAVAILABLE"))
        }
        val configFetch = remote.fetchConfig(serial)
        configFetch.payload?.let { terminal.commitConfig(it) }
        val tablesFetch = remote.fetchTables(serial, terminal.current.tables?.version ?: 0)
        tablesFetch.payload?.let { terminal.commitTables(it) }

        val current = terminal.current
        val config = current.config ?: return report(skipped = true, warnings = listOf("NOT_READY"), drained = drained)
        val usable = CapkPolicy.usable(current.tables, services.clock.today())
        val kernelWarnings = cards.loadEmvTables(usable.tables, config.terminalCountryCode)
        terminal.markSynced()
        return SyncReport(
            skipped = false,
            configVersion = config.version,
            tablesVersion = usable.tables?.version,
            warnings = configFetch.warnings + tablesFetch.warnings + usable.warnings + kernelWarnings,
            outboxSent = drained.sent,
            outboxRetried = drained.retried,
        )
    }

    /** Relatório devolvido quando o sincronismo não pode rodar agora (pagamento em andamento). */
    fun busyReport(): SyncReport = report(skipped = true, warnings = listOf("BUSY"))

    private fun report(skipped: Boolean, warnings: List<String>, drained: DrainReport? = null): SyncReport {
        val current = terminal.current
        return SyncReport(
            skipped = skipped,
            configVersion = current.config?.version,
            tablesVersion = current.tables?.version,
            warnings = warnings,
            outboxSent = drained?.sent ?: 0,
            outboxRetried = drained?.retried ?: 0,
        )
    }
}
