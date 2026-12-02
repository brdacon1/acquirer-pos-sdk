package com.acquirer.pos.implementation

import com.acquirer.pos.sdk.BatchResult
import com.acquirer.pos.sdk.Diagnostics
import com.acquirer.pos.sdk.PaymentEvent
import com.acquirer.pos.sdk.PaymentResult
import com.acquirer.pos.sdk.SdkError
import com.acquirer.pos.sdk.SdkState
import com.acquirer.pos.sdk.SyncResult
import com.acquirer.pos.sdk.TransactionInfo
import com.acquirer.pos.sdk.TransactionStatus

import com.acquirer.pos.modules.payment.domain.entity.BatchOutcome
import com.acquirer.pos.modules.payment.domain.entity.DeclineReason as CoreDecline
import com.acquirer.pos.modules.payment.domain.entity.PaymentOutcome
import com.acquirer.pos.modules.payment.domain.entity.ReceiptData as CoreReceipt
import com.acquirer.pos.modules.payment.terminal.domain.entity.CoreState
import com.acquirer.pos.modules.payment.terminal.domain.entity.DiagnosticsSnapshot
import com.acquirer.pos.modules.payment.terminal.domain.entity.InitResult as CoreInit
import com.acquirer.pos.modules.payment.terminal.domain.entity.SyncReport
import com.acquirer.pos.modules.payment.terminal.domain.entity.TerminalSnapshot
import com.acquirer.pos.modules.payment.transaction.domain.entity.TransactionRecord
import com.acquirer.pos.modules.payment.transaction.domain.entity.TxState
import com.acquirer.pos.sdk.*
import com.acquirer.terminal.contract.EntryMode as CoreEntryMode
import com.acquirer.terminal.contract.Failure
import com.acquirer.terminal.contract.PaymentType as CorePaymentType
import com.acquirer.terminal.contract.TransactionId as CoreTransactionId
import com.acquirer.terminal.contract.kernel.CardApplication as CoreCardApplication
import com.acquirer.terminal.contract.kernel.MessageCode as CoreMessageCode
import com.acquirer.terminal.contract.kernel.TerminalEvent
import kotlinx.coroutines.ExperimentalForInheritanceCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * Camada anticorrupção entre o vocabulário do núcleo e o contrato público.
 * Mantém o contrato estável mesmo que o núcleo mude por dentro.
 */

/** Vocabulário: o terminal e o pagamento têm tipos com o mesmo nome; a conversão fica só na fronteira. */
internal fun CoreTransactionId.toPublic(): TransactionId = TransactionId(value)
internal fun TransactionId.toCore(): CoreTransactionId = CoreTransactionId(value)
internal fun CorePaymentType.toPublic(): PaymentType = PaymentType.valueOf(name)
internal fun PaymentType.toCore(): CorePaymentType = CorePaymentType.valueOf(name)
internal fun CoreEntryMode.toPublic(): EntryMode = EntryMode.valueOf(name)
internal fun CoreCardApplication.toPublic(): CardApplication = CardApplication(label, aid, priority)
internal fun CoreMessageCode.toPublic(): MessageCode = MessageCode.valueOf(name)

internal fun CoreState.toPublic(): SdkState = SdkState.valueOf(name)

/**
 * Estado público como visão do estado do núcleo. `value` é síncrono: o que o app lê logo após
 * `shutdown()` ou `initialize()` já é o estado atual, sem defasagem de coroutine.
 */
@OptIn(ExperimentalForInheritanceCoroutinesApi::class)
internal class PublicStateFlow(
    private val snapshot: StateFlow<TerminalSnapshot>,
    private val running: StateFlow<Boolean>,
) : StateFlow<SdkState> {
    override val value: SdkState
        get() = if (running.value) SdkState.BUSY else snapshot.value.status.toPublic()

    override val replayCache: List<SdkState>
        get() = listOf(value)

    override suspend fun collect(collector: FlowCollector<SdkState>): Nothing {
        combine(snapshot, running) { s, r -> if (r) SdkState.BUSY else s.status.toPublic() }
            .distinctUntilChanged()
            .collect(collector)
        awaitCancellation()
    }
}

internal fun PaymentOutcome.toPublic(): PaymentResult = when (this) {
    is PaymentOutcome.Approved -> PaymentResult.Approved(receipt.toPublic())
    is PaymentOutcome.Declined -> PaymentResult.Declined(transactionId.toPublic(), reason.toPublic())
    is PaymentOutcome.NotCompleted -> PaymentResult.NotCompleted(transactionId.toPublic())
    is PaymentOutcome.Failed -> PaymentResult.Failed(failure.toPublic())
    PaymentOutcome.Cancelled -> PaymentResult.Cancelled
}

internal fun CoreReceipt.toPublic(): ReceiptData = ReceiptData(
    transactionId = transactionId.toPublic(),
    maskedPan = maskedPan,
    brand = brand,
    aid = aid,
    hostNsu = hostNsu,
    authorizationCode = authorizationCode,
    amount = amount,
    currencyCode = currencyCode,
    installments = installments,
    type = type.toPublic(),
    entryMode = entryMode.toPublic(),
    timestampMillis = timestampMillis,
)

internal fun CoreDecline.toPublic(): DeclineReason = when (this) {
    CoreDecline.ISSUER -> DeclineReason.ISSUER
    CoreDecline.CARD -> DeclineReason.CARD
    CoreDecline.HOST -> DeclineReason.HOST
}

internal fun Failure.toPublic(): SdkError = when (this) {
    Failure.NotInitialized -> SdkError.NotInitialized
    Failure.Busy -> SdkError.Busy
    is Failure.TerminalBlocked -> SdkError.TerminalBlocked
    Failure.NoTables -> SdkError.NoTables
    Failure.PendingSync -> SdkError.PendingSync
    Failure.CardNotSupported -> SdkError.CardNotSupported
    Failure.CardBlocked -> SdkError.CardBlocked
    Failure.PinBlocked -> SdkError.PinBlocked
    Failure.CardRemoved -> SdkError.CardRemoved
    Failure.Timeout -> SdkError.Timeout
    Failure.HostUnavailable -> SdkError.HostUnavailable
    is Failure.InvalidRequest -> SdkError.InvalidRequest(field)
    is Failure.Internal -> SdkError.Internal(diagnosticId)
}

internal fun CoreInit.toPublic(): InitResult = when (this) {
    is CoreInit.Ready -> InitResult.Ready(warnings)
    is CoreInit.Blocked -> InitResult.Blocked(reason)
    is CoreInit.Failed -> InitResult.Failed(failure.toPublic())
}

internal fun BatchOutcome.toPublic(): BatchResult = when (this) {
    is BatchOutcome.Closed -> BatchResult.Closed(count, totalAmount, accepted, divergences)
    is BatchOutcome.Refused -> BatchResult.Refused(failure.toPublic())
}

internal fun SyncReport.toPublic(): SyncResult = SyncResult(
    skipped = skipped,
    configVersion = configVersion,
    tablesVersion = tablesVersion,
    warnings = warnings,
    outboxSent = outboxSent,
    outboxRetried = outboxRetried,
)

internal fun DiagnosticsSnapshot.toPublic(): Diagnostics = Diagnostics(
    sdkVersion = sdkVersion,
    state = state.toPublic(),
    tablesVersion = tablesVersion,
    configVersion = configVersion,
    pendingOutbox = pendingOutbox,
    deadLetters = deadLetters,
    lastSyncMillis = lastSyncMillis,
)

internal fun TransactionRecord.toInfo(): TransactionInfo = TransactionInfo(
    id = id.toPublic(),
    status = state.toStatus(),
    type = type.toPublic(),
    amount = amount,
    installments = installments,
    maskedPan = maskedPan,
    hostNsu = hostNsu,
    nsu = nsu,
    externalReference = externalReference,
    createdAtMillis = createdAtMillis,
)

internal fun TxState.toStatus(): TransactionStatus = when (this) {
    TxState.STARTED, TxState.CARD_READ, TxState.SENT, TxState.HOST_APPROVED -> TransactionStatus.IN_PROGRESS
    TxState.APPROVED -> TransactionStatus.APPROVED
    TxState.CONFIRMED -> TransactionStatus.CONFIRMED
    TxState.DECLINED -> TransactionStatus.DECLINED
    TxState.PENDING_REVERSAL -> TransactionStatus.NOT_COMPLETED
    TxState.REVERSED -> TransactionStatus.REVERSED
    TxState.VOIDED -> TransactionStatus.VOIDED
    TxState.FAILED -> TransactionStatus.FAILED
}

internal fun TerminalEvent.toPublic(): PaymentEvent = when (this) {
    is TerminalEvent.WaitingCard -> PaymentEvent.WaitingCard(modes.map { it.toPublic() }.toSet())
    is TerminalEvent.CardDetected -> PaymentEvent.CardDetected(mode.toPublic())
    is TerminalEvent.EnterPin -> PaymentEvent.EnterPin(attemptsLeft)
    TerminalEvent.Processing -> PaymentEvent.Processing
    TerminalEvent.RemoveCard -> PaymentEvent.RemoveCard
    is TerminalEvent.Message -> PaymentEvent.Message(code.toPublic())
}
