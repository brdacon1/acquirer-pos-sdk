package com.acquirer.pos.modules.payment.terminal.domain.repository

import com.acquirer.pos.modules.payment.terminal.domain.entity.Fetched

/** Configuração e tabelas do backend, já verificadas. Buscar nunca grava: quem grava é o TerminalRepository. */
interface TerminalRemoteRepository {
    suspend fun fetchConfig(serial: String): Fetched

    /** [currentVersion] = 0 quando ainda não há tabela. */
    suspend fun fetchTables(serial: String, currentVersion: Int): Fetched
}
