package com.acquirer.terminal.contract

/**
 * Vocabulário compartilhado entre o núcleo e os adapters.
 *
 * Só tipos neutros aqui: nada de tipo de fabricante ou de rede (camada anticorrupção).
 */

/** Identificador da venda (UUID v4), gerado pelo SDK antes de qualquer I/O. */
@JvmInline
value class TransactionId(val value: String) {
    init {
        require(value.isNotBlank()) { "transactionId não pode ser vazio" }
    }
}

enum class PaymentType { CREDIT, DEBIT, VOUCHER }

/** Como o cartão foi lido. FALLBACK para tarja só é permitido após ChipReadFailure (doc §12.1). */
enum class EntryMode { CHIP, CONTACTLESS, MAGSTRIPE, MANUAL }

enum class DeviceCapability { CONTACT, CONTACTLESS, MAGSTRIPE, PIN_PAD, PRINTER }

/** Pré-requisito de cada operação: "tem esta capacidade?" — o núcleo nunca olha o nome do modelo. */
data class DeviceInfo(
    val serial: String,
    val model: String,
    val firmware: String,
    val kernelVersion: String,
    val tamperFree: Boolean,
    val capabilities: Set<DeviceCapability>,
)
