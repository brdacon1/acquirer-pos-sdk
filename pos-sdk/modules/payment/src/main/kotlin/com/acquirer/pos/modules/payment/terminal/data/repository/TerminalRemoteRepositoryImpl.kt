package com.acquirer.pos.modules.payment.terminal.data.repository

import com.acquirer.pos.modules.payment.terminal.data.model.EmvTablesCodec
import com.acquirer.pos.modules.payment.terminal.data.model.TerminalConfigCodec
import com.acquirer.pos.modules.payment.terminal.domain.entity.Fetched
import com.acquirer.pos.modules.payment.terminal.domain.repository.TerminalRemoteRepository
import com.acquirer.pos.modules.acquirer.domain.entity.HostCall
import com.acquirer.pos.modules.acquirer.data.datasource.AcquirerDatasource

/** Busca no backend e verifica assinatura e conteúdo. Não escreve em lugar nenhum. */
class TerminalRemoteRepositoryImpl(
    private val gateway: AcquirerDatasource,
) : TerminalRemoteRepository {

    override suspend fun fetchConfig(serial: String): Fetched {
        val remote = when (val call = gateway.fetchConfig(serial)) {
            is HostCall.Ok -> call.value
            else -> return Fetched(null, listOf("CONFIG_FETCH_FAILED"))
        }
        if (!gateway.verify(remote.body, remote.signature)) {
            return Fetched(null, listOf("CONFIG_INVALID_SIGNATURE"))
        }
        return try {
            TerminalConfigCodec.decode(remote.body)
            Fetched(remote, emptyList())
        } catch (e: IllegalArgumentException) {
            Fetched(null, listOf("CONFIG_INVALID_PAYLOAD"))
        }
    }

    override suspend fun fetchTables(serial: String, currentVersion: Int): Fetched {
        val remote = when (val call = gateway.fetchEmvTables(serial, currentVersion)) {
            is HostCall.Ok -> call.value ?: return Fetched(null, emptyList())
            else -> return Fetched(null, listOf("TABLES_FETCH_FAILED"))
        }
        if (!gateway.verify(remote.body, remote.signature)) {
            return Fetched(null, listOf("TABLES_INVALID_SIGNATURE"))
        }
        return try {
            EmvTablesCodec.decode(remote.body)
            Fetched(remote, emptyList())
        } catch (e: IllegalArgumentException) {
            Fetched(null, listOf("TABLES_INVALID_PAYLOAD"))
        }
    }
}
