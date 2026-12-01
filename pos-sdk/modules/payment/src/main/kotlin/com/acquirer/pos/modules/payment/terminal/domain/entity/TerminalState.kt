package com.acquirer.pos.modules.payment.terminal.domain.entity

import com.acquirer.terminal.contract.Failure
import com.acquirer.pos.modules.payment.terminal.domain.entity.EmvTables
import com.acquirer.pos.modules.payment.terminal.domain.entity.TerminalConfig
import com.acquirer.pos.modules.payment.terminal.domain.usecase.CapkPolicy
import com.acquirer.pos.modules.acquirer.domain.entity.SignedPayload

/** Estado armazenado do terminal. BUSY é derivado de uma operação em andamento (fachada), não armazenado. */
enum class CoreState { NOT_INITIALIZED, INITIALIZING, READY, BLOCKED }

sealed interface InitResult {
    data class Ready(val warnings: List<String>) : InitResult

    data class Blocked(val reason: String) : InitResult

    data class Failed(val failure: Failure) : InitResult
}

data class DiagnosticsSnapshot(
    val sdkVersion: String,
    val state: CoreState,
    val tablesVersion: Int?,
    val configVersion: Int?,
    val pendingOutbox: Int,
    val deadLetters: Int,
    val lastSyncMillis: Long?,
)

/**
 * Foto consistente do terminal: única fonte de verdade para status, configuração,
 * tabelas, resultado da inicialização e último sincronismo.
 */
data class TerminalSnapshot(
    val status: CoreState = CoreState.NOT_INITIALIZED,
    val blockedReason: String? = null,
    val config: TerminalConfig? = null,
    /** Última tabela válida, sem filtro de CAPK. O filtro por data é derivado (ver CapkPolicy). */
    val tables: EmvTables? = null,
    val initResult: InitResult? = null,
    val lastSyncMillis: Long? = null,
)

data class SyncReport(
    val skipped: Boolean,
    val configVersion: Int?,
    val tablesVersion: Int?,
    val warnings: List<String>,
    val outboxSent: Int,
    val outboxRetried: Int,
)

/** Resultado de uma busca remota. O payload só vem se a assinatura e o conteúdo foram verificados. */
data class Fetched(val payload: SignedPayload?, val warnings: List<String>)
