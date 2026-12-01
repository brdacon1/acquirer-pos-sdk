package com.acquirer.pos.modules.payment.terminal.data.repository

import com.acquirer.terminal.contract.system.SystemDatasource
import com.acquirer.pos.modules.payment.terminal.data.datasource.TerminalDatasource

import com.acquirer.pos.modules.payment.terminal.data.model.EmvTablesCodec
import com.acquirer.pos.modules.payment.terminal.data.model.TerminalConfigCodec
import com.acquirer.pos.modules.payment.terminal.domain.entity.CoreState
import com.acquirer.pos.modules.payment.terminal.domain.entity.InitResult
import com.acquirer.pos.modules.payment.terminal.domain.entity.TerminalSnapshot
import com.acquirer.pos.modules.payment.terminal.domain.repository.TerminalRepository
import com.acquirer.pos.modules.acquirer.domain.entity.SignedPayload
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Implementação do dono do estado do terminal. Grava no storage e na memória no mesmo passo. */
class TerminalRepositoryImpl(
    private val storage: TerminalDatasource,
    private val clock: SystemDatasource,
) : TerminalRepository {

    private val store = MutableStateFlow(TerminalSnapshot())

    override val snapshot: StateFlow<TerminalSnapshot> = store.asStateFlow()

    override val current: TerminalSnapshot
        get() = store.value

    override suspend fun restore() {
        val config = storage.currentConfig()?.let { runCatching { TerminalConfigCodec.decode(it.body) }.getOrNull() }
        val tables = storage.currentTables()?.let { runCatching { EmvTablesCodec.decode(it.body) }.getOrNull() }
        store.update { it.copy(config = config, tables = tables) }
    }

    override suspend fun commitConfig(payload: SignedPayload) {
        val config = TerminalConfigCodec.decode(payload.body)
        storage.saveConfig(payload)
        store.update { it.copy(config = config) }
    }

    override suspend fun commitTables(payload: SignedPayload) {
        val tables = EmvTablesCodec.decode(payload.body)
        storage.saveTables(payload)
        store.update { it.copy(tables = tables) }
    }

    override fun setStatus(status: CoreState, blockedReason: String?) {
        store.update { it.copy(status = status, blockedReason = blockedReason) }
    }

    override fun recordInit(result: InitResult?) {
        store.update { it.copy(initResult = result) }
    }

    override fun markSynced() {
        store.update { it.copy(lastSyncMillis = clock.nowMillis()) }
    }
}
