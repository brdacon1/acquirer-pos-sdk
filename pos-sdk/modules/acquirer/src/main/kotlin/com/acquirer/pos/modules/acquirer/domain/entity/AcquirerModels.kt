package com.acquirer.pos.modules.acquirer.domain.entity

import com.acquirer.terminal.contract.EntryMode
import com.acquirer.terminal.contract.PaymentType
import com.acquirer.terminal.contract.TransactionId

/**
 * Resultado de uma chamada ao backend, com a incerteza explícita (doc §10.3).
 *
 * - [NotSent]: falhou antes de sair — não há nada a desfazer.
 * - [Unknown]: saiu e não se sabe o resultado (timeout, 5xx) — vira reversão.
 * - [Rejected]: resposta clara de erro (4xx).
 */
sealed interface HostCall<out T> {
    data class Ok<T>(val value: T) : HostCall<T>

    data class Rejected(val code: String) : HostCall<Nothing>

    data object NotSent : HostCall<Nothing>

    data object Unknown : HostCall<Nothing>
}

/** Payload vindo do backend com assinatura; o SDK verifica antes de usar. */
data class SignedPayload(val body: ByteArray, val signature: ByteArray)

data class AuthorizationRequest(
    val transactionId: TransactionId,
    val terminalSerial: String,
    val nsu: Int,
    val amount: Long,
    val currencyCode: String,
    val paymentType: PaymentType,
    val installments: Int,
    val entryMode: EntryMode,
    val maskedPan: String,
    val aid: String,
    /** TLV do chip, intacto desde o kernel (invariante 4, doc §6.2). */
    val emvData: ByteArray,
    val sdkVersion: String,
    val tablesVersion: Int,
    val configVersion: Int,
)

data class AuthorizationResponse(
    val approved: Boolean,
    val responseCode: String,
    val hostNsu: String,
    val authorizationCode: String?,
    val issuerAuthenticationData: ByteArray?,
    val issuerScripts: List<ByteArray>,
)

data class ReversalRequest(
    val transactionId: TransactionId,
    val nsu: Int,
    val hostNsu: String?,
    val amount: Long,
    val reason: String,
)

data class CancellationRequest(
    val transactionId: TransactionId,
    val originalTransactionId: TransactionId,
    val originalHostNsu: String?,
    val amount: Long,
)

enum class RemoteStatus { APPROVED, CANCELLED, REVERSED, UNKNOWN }

data class BatchSummary(
    val terminalSerial: String,
    val date: String,
    val count: Int,
    val totalAmount: Long,
    val nsuFrom: Int?,
    val nsuTo: Int?,
)

data class BatchReconciliation(val accepted: Boolean, val divergences: Int)

