package com.acquirer.pos.modules.payment.transaction.domain.entity

import com.acquirer.terminal.contract.EntryMode
import com.acquirer.terminal.contract.PaymentType
import com.acquirer.terminal.contract.TransactionId
import com.acquirer.pos.modules.acquirer.domain.entity.SignedPayload

/** Estados da transação (doc §6.1). A tabela de transições fica no núcleo. */
enum class TxState {
    STARTED,
    CARD_READ,
    SENT,
    HOST_APPROVED,
    APPROVED,
    CONFIRMED,
    DECLINED,
    PENDING_REVERSAL,
    REVERSED,
    VOIDED,
    FAILED,
}

enum class Operation { SALE, VOID }

/**
 * Registro persistido. Nunca contém PAN completo, trilha, TLV completo ou PIN (doc §3.2).
 * Só o mascarado (6 primeiros + 4 últimos) vai para cá.
 */
data class TransactionRecord(
    val id: TransactionId,
    val operation: Operation,
    val state: TxState,
    val nsu: Int,
    val type: PaymentType,
    val amount: Long,
    val currencyCode: String,
    val installments: Int,
    val externalReference: String?,
    val entryMode: EntryMode?,
    val maskedPan: String?,
    val aid: String?,
    val brand: String?,
    val hostNsu: String?,
    val authorizationCode: String?,
    val responseCode: String?,
    /** Código interno do motivo (ex.: HOST_TIMEOUT). Nunca texto livre com dado sensível. */
    val reason: String?,
    val originalTransactionId: TransactionId?,
    val tablesVersion: Int,
    val configVersion: Int,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
)

enum class OutboxKind { REVERSAL, CONFIRMATION }

/** Item pendente de envio ao host. A chave impede duplicar (doc §11.2). */
data class OutboxItem(
    val kind: OutboxKind,
    val transactionId: TransactionId,
    val attempts: Int,
    val nextAttemptAtMillis: Long,
    val createdAtMillis: Long,
    val lastError: String?,
) {
    val key: String = "${kind.prefix()}:${transactionId.value}"

    private fun OutboxKind.prefix(): String = if (this == OutboxKind.REVERSAL) "REV" else "CNF"
}

