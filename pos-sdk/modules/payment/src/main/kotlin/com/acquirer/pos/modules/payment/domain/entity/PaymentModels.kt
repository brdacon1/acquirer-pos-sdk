package com.acquirer.pos.modules.payment.domain.entity

import com.acquirer.terminal.contract.Failure

import com.acquirer.terminal.contract.EntryMode
import com.acquirer.terminal.contract.PaymentType
import com.acquirer.terminal.contract.TransactionId

enum class DeclineReason { ISSUER, CARD, HOST }

data class ReceiptData(
    val transactionId: TransactionId,
    val maskedPan: String,
    val brand: String,
    val aid: String,
    val hostNsu: String?,
    val authorizationCode: String?,
    val amount: Long,
    val currencyCode: String,
    val installments: Int,
    val type: PaymentType,
    val entryMode: EntryMode,
    val timestampMillis: Long,
)

/** Resultado de uma operação de pagamento ou cancelamento, no vocabulário do núcleo. */
sealed interface PaymentOutcome {
    data class Approved(val receipt: ReceiptData) : PaymentOutcome

    data class Declined(val transactionId: TransactionId, val reason: DeclineReason) : PaymentOutcome

    /** Incerteza: a reversão já foi agendada na outbox. */
    data class NotCompleted(val transactionId: TransactionId) : PaymentOutcome

    /** Falhou sem chegar ao host (ou, no cancelamento, sem confirmação). */
    data class Failed(val failure: Failure) : PaymentOutcome

    data object Cancelled : PaymentOutcome
}

data class SaleRequest(
    val amount: Long,
    val type: PaymentType,
    val installments: Int,
    val externalReference: String?,
)

data class VoidRequest(val transactionId: TransactionId)

sealed interface BatchOutcome {
    data class Closed(val count: Int, val totalAmount: Long, val accepted: Boolean, val divergences: Int) : BatchOutcome

    data class Refused(val failure: Failure) : BatchOutcome
}
