package com.acquirer.pos.sdk

/** Versão do SDK. Vai em todo request, log e heartbeat (doc §2). */
public object SdkInfo {
    public const val VERSION: String = "0.1.0"
}

public enum class SdkState { NOT_INITIALIZED, INITIALIZING, READY, BUSY, SYNCING, BLOCKED }

/** Erros públicos. Detalhe técnico fica só nos logs, identificado por diagnosticId. */
public sealed interface SdkError {
    public data object NotInitialized : SdkError

    public data object Busy : SdkError

    public data object TerminalBlocked : SdkError

    public data object NoTables : SdkError

    public data object PendingSync : SdkError

    public data object CardNotSupported : SdkError

    public data object CardBlocked : SdkError

    public data object PinBlocked : SdkError

    public data object CardRemoved : SdkError

    public data object Timeout : SdkError

    public data object HostUnavailable : SdkError

    public data class InvalidRequest(val field: String) : SdkError

    public data class Internal(val diagnosticId: String) : SdkError
}

public sealed interface InitResult {
    public data class Ready(val warnings: List<String>) : InitResult

    public data class Blocked(val reason: String) : InitResult

    public data class Failed(val error: SdkError) : InitResult
}

/** Pedido de venda. Valor em centavos, > 0. Parcelas só para crédito. */
public data class PaymentRequest(
    val amount: Long,
    val type: PaymentType,
    val installments: Int = 1,
    val externalReference: String? = null,
)

public data class CancellationRequest(val transactionId: TransactionId)

/** Eventos para a UI. O app desenha a tela; o SDK não desenha. */
public sealed interface PaymentEvent {
    /** Leitor aguarda o cartão. [modes]: como o cliente pode apresentá-lo (aproximar e/ou inserir). */
    public data class WaitingCard(val modes: Set<EntryMode>) : PaymentEvent

    public data class CardDetected(val mode: EntryMode) : PaymentEvent

    public data class SelectApplication(val options: List<CardApplication>) : PaymentEvent

    public data class EnterPin(val attemptsLeft: Int?) : PaymentEvent

    public data object Processing : PaymentEvent

    public data object RemoveCard : PaymentEvent

    public data class Message(val code: MessageCode) : PaymentEvent
}

/** Resposta do app à lista de aplicações (AID) do cartão. */
public data class AppSelectionAnswer(val index: Int)

public sealed interface PaymentResult {
    public data class Approved(val receipt: ReceiptData) : PaymentResult

    public data class Declined(val id: TransactionId, val reason: DeclineReason) : PaymentResult

    /** Incerteza: a reversão já está agendada. Consultar com transactionStatus. */
    public data class NotCompleted(val id: TransactionId) : PaymentResult

    /** Não chegou ao host (ou o cancelamento não foi confirmado). */
    public data class Failed(val error: SdkError) : PaymentResult

    public data object Cancelled : PaymentResult
}

public enum class DeclineReason { ISSUER, CARD, HOST }

/** Comprovante: só dados permitidos (PAN mascarado, sem trilha, sem TLV). O app formata e imprime. */
public data class ReceiptData(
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

public enum class TransactionStatus { IN_PROGRESS, APPROVED, CONFIRMED, DECLINED, NOT_COMPLETED, REVERSED, VOIDED, FAILED }

public data class TransactionInfo(
    val id: TransactionId,
    val status: TransactionStatus,
    val type: PaymentType,
    val amount: Long,
    val installments: Int,
    val maskedPan: String?,
    val hostNsu: String?,
    val nsu: Int,
    val externalReference: String?,
    val createdAtMillis: Long,
)

public sealed interface BatchResult {
    public data class Closed(val count: Int, val totalAmount: Long, val accepted: Boolean, val divergences: Int) : BatchResult

    public data class Refused(val error: SdkError) : BatchResult
}

public data class SyncResult(
    val skipped: Boolean,
    val configVersion: Int?,
    val tablesVersion: Int?,
    val warnings: List<String>,
    val outboxSent: Int,
    val outboxRetried: Int,
)

public data class Diagnostics(
    val sdkVersion: String,
    val state: SdkState,
    val tablesVersion: Int?,
    val configVersion: Int?,
    val pendingOutbox: Int,
    val deadLetters: Int,
    val lastSyncMillis: Long?,
)
