package com.acquirer.pos.modules.acquirer.data.datasource

import com.acquirer.pos.modules.acquirer.data.datasource.AcquirerDatasource

import com.acquirer.terminal.contract.TransactionId
import com.acquirer.pos.modules.acquirer.domain.entity.AuthorizationRequest
import com.acquirer.pos.modules.acquirer.domain.entity.AuthorizationResponse
import com.acquirer.pos.modules.acquirer.domain.entity.BatchReconciliation
import com.acquirer.pos.modules.acquirer.domain.entity.BatchSummary
import com.acquirer.pos.modules.acquirer.domain.entity.CancellationRequest
import com.acquirer.pos.modules.acquirer.domain.entity.HostCall
import com.acquirer.pos.modules.acquirer.domain.entity.RemoteStatus
import com.acquirer.pos.modules.acquirer.domain.entity.ReversalRequest
import com.acquirer.pos.modules.acquirer.domain.entity.SignedPayload
import kotlinx.coroutines.delay
import java.util.ArrayDeque
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import java.security.MessageDigest

/**
 * Assinatura de payloads com HMAC-SHA256. Só para simulação: o produto real usa assinatura
 * assimétrica com chave pública fixada no app.
 */
class HmacSigner(private val key: ByteArray) {
    fun sign(body: ByteArray): SignedPayload = SignedPayload(body, mac(body))

        fun verify(body: ByteArray, signature: ByteArray): Boolean = MessageDigest.isEqual(mac(body), signature)

    private fun mac(body: ByteArray): ByteArray {
        val instance = Mac.getInstance("HmacSHA256")
        instance.init(SecretKeySpec(key, "HmacSHA256"))
        return instance.doFinal(body)
    }
}

/**
 * Backend simulado: publica config e tabelas assinadas e responde às operações transacionais.
 * Cada operação consome o próximo item do roteiro; sem roteiro, responde com sucesso.
 */
class FakeHost(private val signer: HmacSigner) : AcquirerDatasource {
    override fun verify(body: ByteArray, signature: ByteArray): Boolean = signer.verify(body, signature)

    private var config: SignedPayload? = null
    private var tables: SignedPayload? = null
    private var tablesVersion: Int = 0

    private val authorizationScript = ArrayDeque<HostCall<AuthorizationResponse>>()
    private val reversalScript = ArrayDeque<HostCall<Unit>>()
    private val cancelScript = ArrayDeque<HostCall<Unit>>()
    private val statusScript = ArrayDeque<HostCall<RemoteStatus>>()
    private val hostNsu = AtomicInteger(1000)

    /** Atraso artificial antes de responder (para testar timeout do núcleo). */
    var authorizationDelayMillis: Long = 0

    val authorizations = mutableListOf<AuthorizationRequest>()
    val reversals = mutableListOf<ReversalRequest>()
    val confirmations = mutableListOf<TransactionId>()
    val cancellations = mutableListOf<CancellationRequest>()
    val batches = mutableListOf<BatchSummary>()

    fun publishConfig(body: ByteArray) {
        this.config = signer.sign(body)
    }

    /** Publica tabelas já codificadas; [version] é a versão que o backend anuncia. */
    fun publishTables(body: ByteArray, version: Int) {
        this.tables = signer.sign(body)
        this.tablesVersion = version
    }

    /** Publica um payload já assinado ou adulterado de propósito (para testar verificação). */
    fun publishRawTables(payload: SignedPayload, version: Int) {
        this.tables = payload
        this.tablesVersion = version
    }

    fun scriptAuthorization(vararg calls: HostCall<AuthorizationResponse>) = calls.forEach { authorizationScript.addLast(it) }

    fun scriptReversal(vararg calls: HostCall<Unit>) = calls.forEach { reversalScript.addLast(it) }

    fun scriptCancel(vararg calls: HostCall<Unit>) = calls.forEach { cancelScript.addLast(it) }

    fun scriptStatus(vararg calls: HostCall<RemoteStatus>) = calls.forEach { statusScript.addLast(it) }

    override suspend fun authorize(request: AuthorizationRequest): HostCall<AuthorizationResponse> {
        authorizations += request
        if (authorizationDelayMillis > 0) delay(authorizationDelayMillis)
        return authorizationScript.pollFirst() ?: HostCall.Ok(approved(request))
    }

    override suspend fun cancel(request: CancellationRequest): HostCall<Unit> {
        cancellations += request
        return cancelScript.pollFirst() ?: HostCall.Ok(Unit)
    }

    override suspend fun confirm(transactionId: TransactionId): HostCall<Unit> {
        confirmations += transactionId
        return HostCall.Ok(Unit)
    }

    override suspend fun reverse(request: ReversalRequest): HostCall<Unit> {
        reversals += request
        return reversalScript.pollFirst() ?: HostCall.Ok(Unit)
    }

    override suspend fun status(transactionId: TransactionId): HostCall<RemoteStatus> =
        statusScript.pollFirst() ?: HostCall.Ok(RemoteStatus.UNKNOWN)

    override suspend fun closeBatch(summary: BatchSummary): HostCall<BatchReconciliation> {
        batches += summary
        return HostCall.Ok(BatchReconciliation(accepted = true, divergences = 0))
    }

    override suspend fun fetchConfig(serial: String): HostCall<SignedPayload> =
        config?.let { HostCall.Ok(it) } ?: HostCall.Rejected("CONFIG_NOT_PUBLISHED")

    override suspend fun fetchEmvTables(serial: String, currentVersion: Int): HostCall<SignedPayload?> = when {
        tables == null -> HostCall.Rejected("TABLES_NOT_PUBLISHED")
        currentVersion >= tablesVersion -> HostCall.Ok(null)
        else -> HostCall.Ok(tables)
    }

    private fun approved(request: AuthorizationRequest) = AuthorizationResponse(
        approved = true,
        responseCode = "00",
        hostNsu = hostNsu.incrementAndGet().toString(),
        authorizationCode = "A${request.nsu.toString().padStart(5, '0')}",
        issuerAuthenticationData = ByteArray(8) { 0x5A },
        issuerScripts = emptyList(),
    )
}
