package com.acquirer.terminal.contract.kernel

import com.acquirer.terminal.contract.EntryMode
import com.acquirer.terminal.contract.FailureReason
import com.acquirer.terminal.contract.Outcome
import com.acquirer.terminal.contract.PaymentType
import com.acquirer.terminal.contract.TransactionId

data class KernelStartRequest(
    val transactionId: TransactionId,
    val amount: Long,
    val currencyCode: String,
    val paymentType: PaymentType,
    val installments: Int,
    /** Política do merchant: forçar online (ativa o bit "Merchant forced transaction online" na TVR). */
    val forceOnline: Boolean,
    /** Modo pelo qual o leitor recebeu o cartão (contato ou aproximação). Vai para o [CardSnapshot]. */
    val entryMode: EntryMode,
)

sealed interface KernelStart {
    /** Cartão pediu ARQC. [card] traz TLV de DE 55 e dados mascarados. */
    data class Online(val card: CardSnapshot) : KernelStart

    /** Fim sem host: recusa offline (AAC) ou falha. */
    data class Finished(val outcome: KernelOutcome) : KernelStart
}

data class CardSnapshot(
    val maskedPan: String,
    val aid: ByteArray,
    val brand: String,
    val entryMode: EntryMode,
    /** TLV com os dados do chip que vão ao host (sem PAN em claro, sem trilha). */
    val emvData: ByteArray,
)

sealed interface HostEmvResult {
    /** Host aprovou: ARPC (tag 91) e scripts (tags 71/72) voltam ao chip. */
    data class Approved(val issuerAuthenticationData: ByteArray?, val issuerScripts: List<ByteArray>) : HostEmvResult

    data class Declined(val responseCode: String) : HostEmvResult

    /** Host não respondeu: o chip aplica TAC/IAC Default (doc §10.7). */
    data object UnableToGoOnline : HostEmvResult
}

sealed interface KernelOutcome {
    data class Approved(val cryptogram: ByteArray) : KernelOutcome

    data class Declined(val cryptogram: ByteArray?) : KernelOutcome

    data class Failed(val reason: FailureReason) : KernelOutcome
}

/** Callbacks do kernel para o SDK. Escolha de aplicação é a única resposta síncrona da UI. */
interface KernelCallbacks {
    fun onEvent(event: TerminalEvent)

    /** Índice escolhido em [options], ou null se o cliente cancelou. */
    suspend fun selectApplication(options: List<CardApplication>): Int?

    /**
     * Pede a senha ao cliente (o SDK emite [TerminalEvent.EnterPin] com [attemptsLeft] e espera).
     * Devolve o PIN digitado, ou null se o cliente cancelou. O PIN nunca vai para log nem para o resultado.
     */
    suspend fun requestPin(attemptsLeft: Int?): String?
}

data class CardApplication(val label: String, val aid: String, val priority: Int)

/** Eventos para a UI. O app desenha a tela a partir deles; o SDK não desenha nada. */
sealed interface TerminalEvent {
    /** Leitor aguarda o cartão. [modes] diz como o cliente pode apresentá-lo (aproximar e/ou inserir). */
    data class WaitingCard(val modes: Set<EntryMode>) : TerminalEvent

    data class CardDetected(val mode: EntryMode) : TerminalEvent

    data class EnterPin(val attemptsLeft: Int?) : TerminalEvent

    data object Processing : TerminalEvent

    data object RemoveCard : TerminalEvent

    data class Message(val code: MessageCode) : TerminalEvent
}

enum class MessageCode { TRY_AGAIN, USE_CHIP, SEE_PHONE }
