package com.acquirer.pos.sdk

/** Identificador da venda (UUID v4). */
@JvmInline
public value class TransactionId public constructor(public val value: String) {
    init {
        require(value.isNotBlank()) { "transactionId não pode ser vazio" }
    }
}

public enum class PaymentType { CREDIT, DEBIT, VOUCHER }

/** Como o cartão foi lido. */
public enum class EntryMode { CHIP, CONTACTLESS, MAGSTRIPE, MANUAL }

/** Aplicação do cartão para o cliente escolher quando há mais de uma. */
public data class CardApplication(val label: String, val aid: String, val priority: Int)

/** Mensagem curta para o cliente, sem texto livre. */
public enum class MessageCode { TRY_AGAIN, USE_CHIP, SEE_PHONE }
