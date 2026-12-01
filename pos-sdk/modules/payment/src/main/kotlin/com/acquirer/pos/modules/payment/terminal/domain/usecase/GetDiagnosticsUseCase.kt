package com.acquirer.pos.modules.payment.terminal.domain.usecase

import com.acquirer.terminal.system.domain.entity.CoreServices

import com.acquirer.pos.modules.payment.terminal.domain.entity.DiagnosticsSnapshot
import com.acquirer.pos.modules.payment.terminal.domain.repository.TerminalRepository
import com.acquirer.pos.modules.payment.transaction.data.datasource.OutboxDatasource

/** Diagnóstico: versões, estado, pendências e último sincronismo. Só leitura. */
class GetDiagnosticsUseCase(
    private val services: CoreServices,
    private val terminal: TerminalRepository,
    private val outbox: OutboxDatasource,
) {
    suspend operator fun invoke(): DiagnosticsSnapshot {
        val current = terminal.current
        return DiagnosticsSnapshot(
            sdkVersion = services.sdkVersion,
            state = current.status,
            tablesVersion = current.tables?.version,
            configVersion = current.config?.version,
            pendingOutbox = outbox.pending().size,
            deadLetters = outbox.deadLetters().size,
            lastSyncMillis = current.lastSyncMillis,
        )
    }
}
