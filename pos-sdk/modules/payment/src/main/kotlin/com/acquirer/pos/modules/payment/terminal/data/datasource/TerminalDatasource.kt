package com.acquirer.pos.modules.payment.terminal.data.datasource

import com.acquirer.pos.modules.acquirer.domain.entity.SignedPayload

/** Armazenamento local de config e tabelas, como vieram do backend (corpo + assinatura). Última válida. */
interface TerminalDatasource {
    suspend fun saveConfig(payload: SignedPayload)
    suspend fun currentConfig(): SignedPayload?
    suspend fun saveTables(payload: SignedPayload)
    suspend fun currentTables(): SignedPayload?
}
