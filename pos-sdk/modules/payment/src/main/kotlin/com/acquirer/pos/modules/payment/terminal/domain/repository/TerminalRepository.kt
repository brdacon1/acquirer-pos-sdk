package com.acquirer.pos.modules.payment.terminal.domain.repository

import com.acquirer.pos.modules.payment.terminal.domain.entity.CoreState
import com.acquirer.pos.modules.payment.terminal.domain.entity.InitResult
import com.acquirer.pos.modules.payment.terminal.domain.entity.TerminalSnapshot
import com.acquirer.pos.modules.acquirer.domain.entity.SignedPayload
import kotlinx.coroutines.flow.StateFlow

/**
 * Dono do estado do terminal (SSoT, §21 do ARCHITECTURE). Único caminho de escrita:
 * config e tabelas só entram por [commitConfig] e [commitTables].
 */
interface TerminalRepository {
    val snapshot: StateFlow<TerminalSnapshot>

    val current: TerminalSnapshot

    /** Carrega a última configuração e as últimas tabelas válidas guardadas. */
    suspend fun restore()

    suspend fun commitConfig(payload: SignedPayload)

    suspend fun commitTables(payload: SignedPayload)

    fun setStatus(status: CoreState, blockedReason: String? = null)

    fun recordInit(result: InitResult?)

    fun markSynced()
}
