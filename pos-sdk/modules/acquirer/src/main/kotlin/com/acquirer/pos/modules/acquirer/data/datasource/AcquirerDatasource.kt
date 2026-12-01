package com.acquirer.pos.modules.acquirer.data.datasource

import com.acquirer.pos.modules.acquirer.domain.entity.CancellationRequest

import com.acquirer.pos.modules.acquirer.domain.entity.AuthorizationRequest
import com.acquirer.pos.modules.acquirer.domain.entity.AuthorizationResponse
import com.acquirer.pos.modules.acquirer.domain.entity.BatchReconciliation
import com.acquirer.pos.modules.acquirer.domain.entity.BatchSummary
import com.acquirer.pos.modules.acquirer.domain.entity.HostCall
import com.acquirer.pos.modules.acquirer.domain.entity.RemoteStatus
import com.acquirer.pos.modules.acquirer.domain.entity.ReversalRequest
import com.acquirer.pos.modules.acquirer.domain.entity.SignedPayload

import com.acquirer.terminal.contract.TransactionId

/**
 * Fonte de dados do backend da adquirente: toda chamada ao host passa por aqui.
 * Produção: cliente HTTP com TLS e chave fixada. Simulação e testes: [FakeHost].
 */
interface AcquirerDatasource {
    suspend fun authorize(request: AuthorizationRequest): HostCall<AuthorizationResponse>
    suspend fun cancel(request: CancellationRequest): HostCall<Unit>
    suspend fun confirm(transactionId: TransactionId): HostCall<Unit>
    suspend fun reverse(request: ReversalRequest): HostCall<Unit>
    suspend fun status(transactionId: TransactionId): HostCall<RemoteStatus>
    suspend fun closeBatch(summary: BatchSummary): HostCall<BatchReconciliation>
    suspend fun fetchConfig(serial: String): HostCall<SignedPayload>
    suspend fun fetchEmvTables(serial: String, currentVersion: Int): HostCall<SignedPayload?>
    fun verify(body: ByteArray, signature: ByteArray): Boolean
}
