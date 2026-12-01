package com.acquirer.pos.modules.payment.terminal.data.datasource

import com.acquirer.pos.modules.payment.terminal.data.datasource.TerminalDatasource

import com.acquirer.pos.modules.acquirer.domain.entity.SignedPayload

/** Simulação em memória do armazenamento de configuração. */
class InMemoryTerminalDatasource : TerminalDatasource {
    @Volatile private var config: SignedPayload? = null
    @Volatile private var tables: SignedPayload? = null

    override suspend fun saveConfig(payload: SignedPayload) {
        config = payload
    }
    override suspend fun currentConfig(): SignedPayload? = config
    override suspend fun saveTables(payload: SignedPayload) {
        tables = payload
    }
    override suspend fun currentTables(): SignedPayload? = tables
}
