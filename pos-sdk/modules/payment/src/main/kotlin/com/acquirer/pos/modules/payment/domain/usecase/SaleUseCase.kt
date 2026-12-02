package com.acquirer.pos.modules.payment.domain.usecase

import com.acquirer.terminal.device.domain.repository.DeviceRepository
import com.acquirer.terminal.system.domain.entity.CoreServices

import com.acquirer.terminal.contract.emv.Hex
import com.acquirer.terminal.contract.emv.OnlineDataValidator
import com.acquirer.pos.modules.payment.transaction.domain.usecase.DrainOutboxUseCase
import com.acquirer.pos.modules.payment.domain.entity.Business
import com.acquirer.pos.modules.payment.domain.entity.DeclineReason
import com.acquirer.terminal.contract.Failure
import com.acquirer.pos.modules.payment.domain.entity.PaymentHooks
import com.acquirer.pos.modules.payment.domain.entity.PaymentOutcome
import com.acquirer.pos.modules.payment.domain.entity.ReceiptData
import com.acquirer.pos.modules.payment.domain.entity.SaleRequest
import com.acquirer.pos.modules.payment.domain.entity.VoidRequest
import com.acquirer.terminal.device.domain.repository.CardRepository
import com.acquirer.pos.modules.payment.terminal.domain.entity.EmvTables
import com.acquirer.pos.modules.payment.terminal.domain.entity.TerminalConfig
import com.acquirer.pos.modules.payment.terminal.domain.repository.TerminalRepository
import com.acquirer.pos.modules.payment.terminal.domain.usecase.CapkPolicy
import com.acquirer.pos.modules.payment.terminal.domain.usecase.TerminalReadiness
import com.acquirer.pos.modules.payment.transaction.domain.entity.TxTransitions
import com.acquirer.terminal.contract.EntryMode
import com.acquirer.terminal.contract.FailureReason
import com.acquirer.terminal.contract.Outcome
import com.acquirer.terminal.contract.kernel.CardApplication
import com.acquirer.terminal.contract.kernel.CardSnapshot
import com.acquirer.terminal.contract.kernel.HostEmvResult
import com.acquirer.terminal.contract.kernel.KernelCallbacks
import com.acquirer.terminal.contract.kernel.KernelOutcome
import com.acquirer.terminal.contract.kernel.KernelStart
import com.acquirer.terminal.contract.kernel.KernelStartRequest
import com.acquirer.terminal.contract.kernel.TerminalEvent
import com.acquirer.pos.modules.acquirer.domain.entity.AuthorizationRequest
import com.acquirer.pos.modules.acquirer.domain.entity.AuthorizationResponse
import com.acquirer.pos.modules.acquirer.data.datasource.AcquirerDatasource
import com.acquirer.pos.modules.acquirer.domain.entity.CancellationRequest
import com.acquirer.pos.modules.acquirer.domain.entity.HostCall
import com.acquirer.pos.modules.acquirer.domain.entity.RemoteStatus
import com.acquirer.pos.modules.payment.transaction.domain.entity.Operation
import com.acquirer.pos.modules.payment.transaction.domain.entity.TransactionRecord
import com.acquirer.pos.modules.payment.transaction.data.datasource.TransactionDatasource
import com.acquirer.pos.modules.payment.transaction.domain.entity.TxState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout

/**
 * Venda com cartão e cancelamento (doc §6.2 e §6.3).
 *
 * Regras que este arquivo garante:
 * - write-ahead: o estado é gravado antes de cada efeito externo (ler cartão, chamar host, concluir no chip);
 * - nada termina com host aprovado sem APPROVED ou reversão agendada;
 * - Unknown nunca vira aprovado nem negado: vira reversão;
 * - o valor enviado ao host é o mesmo do ARQC (validado pelo [OnlineDataValidator]).
 */
class SaleUseCase(
    private val services: CoreServices,
    private val terminal: TerminalRepository,
    private val device: DeviceRepository,
    private val transactions: TransactionDatasource,
    private val host: AcquirerDatasource,
    private val cards: CardRepository,
    private val drainer: DrainOutboxUseCase,
) {
    /** Venda com cartão. As regras de pré-condição ficam aqui; a exclusão mútua é da fachada. */
    suspend fun sale(request: SaleRequest, hooks: PaymentHooks): PaymentOutcome {
        TerminalReadiness.failureFor(terminal.current)?.let { return PaymentOutcome.Failed(it) }
        val snapshot = terminal.current
        val config = snapshot.config ?: return PaymentOutcome.Failed(Failure.NotInitialized)
        val tables = CapkPolicy.usable(snapshot.tables, services.clock.today()).tables
            ?: return PaymentOutcome.Failed(Failure.NoTables)
        RequestValidation.validate(request, config)?.let { return PaymentOutcome.Failed(it) }
        if (drainer.hasOverdueReversal(services.clock.nowMillis(), config.pendingReversalMaxAgeMillis)) {
            return PaymentOutcome.Failed(Failure.PendingSync)
        }
        val info = when (val result = device.info()) {
            is Outcome.Ok -> result.value
            is Outcome.Failed -> return PaymentOutcome.Failed(Failure.Internal("DEVICE_INFO"))
        }
        // Modos vêm do leitor e da configuração: sem nenhum, o terminal não lê este cartão (sem tocar no hardware).
        val modes = Business.cardModes(info.capabilities, request.amount, config.limits.contactlessMaxAmount)
        if (modes.isEmpty()) return PaymentOutcome.Failed(Failure.CardNotSupported)
        return runSale(request, hooks, config, tables, info.serial, modes)
    }

    /** Cancelamento de venda confirmada (VOID). Não lê cartão. */
    suspend fun voidSale(request: VoidRequest): PaymentOutcome {
        TerminalReadiness.failureFor(terminal.current)?.let { return PaymentOutcome.Failed(it) }
        val config = terminal.current.config ?: return PaymentOutcome.Failed(Failure.NotInitialized)
        return runVoid(request, config)
    }

    private suspend fun runSale(
        request: SaleRequest,
        hooks: PaymentHooks,
        config: TerminalConfig,
        tables: EmvTables,
        serial: String,
        modes: Set<EntryMode>,
    ): PaymentOutcome {
        val now = services.clock.nowMillis()
        var tx = TransactionRecord(
            id = services.ids.newTransactionId(),
            operation = Operation.SALE,
            state = TxState.STARTED,
            nsu = transactions.nextNsu(),
            type = request.type,
            amount = request.amount,
            currencyCode = Business.CURRENCY_BRL,
            installments = request.installments,
            externalReference = request.externalReference,
            entryMode = null,
            maskedPan = null,
            aid = null,
            brand = null,
            hostNsu = null,
            authorizationCode = null,
            responseCode = null,
            reason = null,
            originalTransactionId = null,
            tablesVersion = tables.version,
            configVersion = config.version,
            createdAtMillis = now,
            updatedAtMillis = now,
        )
        transactions.save(tx)

        hooks.emit(TerminalEvent.WaitingCard(modes))
        val mode = when (val waited = cards.waitCard(modes, config.timeouts.cardMillis)) {
            is Outcome.Ok -> waited.value
            is Outcome.Failed -> return failBeforeCard(tx, waited.reason)
        }
        hooks.emit(TerminalEvent.CardDetected(mode))

        val started = kernelStart(
            cards.start(
            KernelStartRequest(
                transactionId = tx.id,
                amount = request.amount,
                currencyCode = Business.CURRENCY_BRL,
                paymentType = request.type,
                installments = request.installments,
                forceOnline = config.forceOnline,
                entryMode = mode,
            ),
            callbacks(hooks),
            ),
        )

        return when (started) {
            is KernelStart.Finished -> finishWithoutHost(tx, mode, started.outcome, hooks)
            is KernelStart.Online -> afterCardRead(tx, mode, started.card, request, hooks, config, tables, serial)
        }
    }

    /** Cancelamento de venda já confirmada (VOID). Não lê cartão. */
    private suspend fun runVoid(request: VoidRequest, config: TerminalConfig): PaymentOutcome {
        val original = transactions.get(request.transactionId)
            ?: return PaymentOutcome.Failed(Failure.InvalidRequest("transactionId"))
        if (original.operation != Operation.SALE || original.state != TxState.CONFIRMED) {
            return PaymentOutcome.Failed(Failure.InvalidRequest("state"))
        }

        val now = services.clock.nowMillis()
        var voidTx = TransactionRecord(
            id = services.ids.newTransactionId(),
            operation = Operation.VOID,
            state = TxState.STARTED,
            nsu = transactions.nextNsu(),
            type = original.type,
            amount = original.amount,
            currencyCode = original.currencyCode,
            installments = original.installments,
            externalReference = null,
            entryMode = original.entryMode,
            maskedPan = original.maskedPan,
            aid = original.aid,
            brand = original.brand,
            hostNsu = null,
            authorizationCode = null,
            responseCode = null,
            reason = null,
            originalTransactionId = original.id,
            tablesVersion = original.tablesVersion,
            configVersion = config.version,
            createdAtMillis = now,
            updatedAtMillis = now,
        )
        transactions.save(voidTx)
        voidTx = advance(voidTx, TxState.SENT)

        val call = withDeadline(config.timeouts.hostMillis) {
            host.cancel(
                CancellationRequest(voidTx.id, original.id, original.hostNsu, original.amount),
            )
        }
        return when (call) {
            is HostCall.Ok -> confirmVoid(voidTx, original)
            HostCall.NotSent -> {
                advance(voidTx, TxState.FAILED) { it.copy(reason = "HOST_NOT_SENT") }
                PaymentOutcome.Failed(Failure.HostUnavailable)
            }
            is HostCall.Rejected -> {
                advance(voidTx, TxState.FAILED) { it.copy(responseCode = call.code, reason = "HOST_REJECTED") }
                PaymentOutcome.Declined(voidTx.id, DeclineReason.HOST)
            }
            HostCall.Unknown -> {
                // Saiu e não sabemos o resultado: consulta antes de qualquer decisão (doc §6.3).
                val status = withDeadline(config.timeouts.hostMillis) {
                    host.status(original.id)
                }
                if (status is HostCall.Ok && status.value == RemoteStatus.CANCELLED) {
                    confirmVoid(voidTx, original)
                } else {
                    advance(voidTx, TxState.FAILED) { it.copy(reason = "VOID_UNCERTAIN") }
                    PaymentOutcome.NotCompleted(voidTx.id)
                }
            }
        }
    }

    private suspend fun confirmVoid(voidTx: TransactionRecord, original: TransactionRecord): PaymentOutcome {
        val confirmed = advance(voidTx, TxState.CONFIRMED)
        advance(original, TxState.VOIDED)
        return PaymentOutcome.Approved(receiptOf(confirmed))
    }

    private suspend fun finishWithoutHost(
        tx: TransactionRecord,
        mode: EntryMode,
        outcome: KernelOutcome,
        hooks: PaymentHooks,
    ): PaymentOutcome {
        return when (outcome) {
            is KernelOutcome.Declined -> {
                val read = advance(tx, TxState.CARD_READ) { it.copy(entryMode = mode) }
                advance(read, TxState.DECLINED) { it.copy(reason = "CHIP_OFFLINE_DECLINE") }
                removeCard(hooks)
                PaymentOutcome.Declined(tx.id, DeclineReason.CARD)
            }
            is KernelOutcome.Approved -> {
                // Sem host, o chip não pode aprovar: a política do SDK é online em toda venda.
                services.logger.event("offline_approval_unexpected", "transactionId" to tx.id.value)
                advance(tx, TxState.FAILED) { it.copy(reason = "OFFLINE_TC_UNEXPECTED") }
                removeCard(hooks)
                PaymentOutcome.Failed(Failure.Internal(diagnosticId()))
            }
            is KernelOutcome.Failed -> {
                advance(tx, TxState.FAILED) { it.copy(reason = "KERNEL_" + reasonName(outcome.reason)) }
                outcomeFor(outcome.reason)
            }
        }
    }

    private suspend fun afterCardRead(
        start: TransactionRecord,
        mode: EntryMode,
        card: CardSnapshot,
        request: SaleRequest,
        hooks: PaymentHooks,
        config: TerminalConfig,
        tables: EmvTables,
        serial: String,
    ): PaymentOutcome {
        var tx = advance(start, TxState.CARD_READ) {
            it.copy(
                entryMode = mode,
                maskedPan = card.maskedPan,
                aid = Hex.encode(card.aid),
                brand = card.brand,
            )
        }

        // Validação do DE 55 antes de qualquer coisa que vá ao host (invariantes 4 e 5).
        val issues = OnlineDataValidator.validate(card.emvData, request.amount, Business.CURRENCY_BRL)
        if (issues.isNotEmpty()) {
            services.logger.event("emv_data_rejected", "transactionId" to tx.id.value, "code" to issues.first().code, "tag" to issues.first().tag)
            completeChipUnableOnline(tx)
            advance(tx, TxState.FAILED) { it.copy(reason = "EMV_DATA_INVALID") }
            removeCard(hooks)
            return PaymentOutcome.Failed(Failure.Internal(diagnosticId()))
        }

        if (hooks.isCancelRequested()) {
            completeChipUnableOnline(tx)
            advance(tx, TxState.FAILED) { it.copy(reason = "CANCELLED_BEFORE_SEND") }
            removeCard(hooks)
            return PaymentOutcome.Cancelled
        }

        // Write-ahead: SENT é gravado antes da chamada de rede.
        tx = advance(tx, TxState.SENT)
        hooks.emit(TerminalEvent.Processing)

        val call = callHost(
            AuthorizationRequest(
                transactionId = tx.id,
                terminalSerial = serial,
                nsu = tx.nsu,
                amount = request.amount,
                currencyCode = Business.CURRENCY_BRL,
                paymentType = request.type,
                installments = request.installments,
                entryMode = mode,
                maskedPan = card.maskedPan,
                aid = Hex.encode(card.aid),
                emvData = card.emvData,
                sdkVersion = services.sdkVersion,
                tablesVersion = tables.version,
                configVersion = config.version,
            ),
            config.timeouts.hostMillis,
        )

        return when (call) {
            HostCall.NotSent -> {
                // Não saiu: nada a desfazer.
                advance(tx, TxState.FAILED) { it.copy(reason = "HOST_NOT_SENT") }
                completeChipUnableOnline(tx)
                removeCard(hooks)
                PaymentOutcome.Failed(Failure.HostUnavailable)
            }
            HostCall.Unknown -> {
                // Saiu e não sabemos: reversão agendada, chip encerra sem aprovação.
                advance(tx, TxState.PENDING_REVERSAL) { it.copy(reason = "HOST_TIMEOUT") }
                drainer.enqueueReversal(tx.id)
                completeChipUnableOnline(tx)
                removeCard(hooks)
                PaymentOutcome.NotCompleted(tx.id)
            }
            is HostCall.Rejected -> {
                advance(tx, TxState.DECLINED) { it.copy(responseCode = call.code, reason = "HOST_REJECTED") }
                completeChip(HostEmvResult.Declined(call.code))
                removeCard(hooks)
                PaymentOutcome.Declined(tx.id, DeclineReason.HOST)
            }
            is HostCall.Ok -> afterHostResponse(tx, call.value, hooks)
        }
    }

    private suspend fun afterHostResponse(
        start: TransactionRecord,
        response: AuthorizationResponse,
        hooks: PaymentHooks,
    ): PaymentOutcome {
        if (!response.approved) {
            val declined = advance(start, TxState.DECLINED) {
                it.copy(hostNsu = response.hostNsu, responseCode = response.responseCode, reason = "ISSUER_DECLINED")
            }
            completeChip(HostEmvResult.Declined(response.responseCode))
            removeCard(hooks)
            return PaymentOutcome.Declined(declined.id, DeclineReason.ISSUER)
        }

        var tx = advance(start, TxState.HOST_APPROVED) {
            it.copy(
                hostNsu = response.hostNsu,
                authorizationCode = response.authorizationCode,
                responseCode = response.responseCode,
            )
        }
        // Segundo GENERATE AC: o chip dá a palavra final (invariante 3).
        val chip = completeChip(HostEmvResult.Approved(response.issuerAuthenticationData, response.issuerScripts))
        removeCard(hooks)

        return when (chip) {
            is KernelOutcome.Approved -> {
                tx = advance(tx, TxState.APPROVED)
                drainer.enqueueConfirmation(tx.id)
                PaymentOutcome.Approved(receiptOf(tx))
            }
            is KernelOutcome.Declined, is KernelOutcome.Failed -> {
                // Host aprovou e o chip recusou (ou cartão saiu): reversão automática, nunca cobrança pendurada.
                advance(tx, TxState.PENDING_REVERSAL) { it.copy(reason = "CHIP_REFUSED_AFTER_HOST_APPROVAL") }
                drainer.enqueueReversal(tx.id)
                PaymentOutcome.Declined(tx.id, DeclineReason.CARD)
            }
        }
    }

    // --- helpers -------------------------------------------------------------------------------

    /** Timeout do host: a resposta não chegou no tempo, então o envio é tratado como Unknown. */
    private suspend fun callHost(
        request: AuthorizationRequest,
        timeoutMillis: Long,
    ): HostCall<AuthorizationResponse> = withDeadline(timeoutMillis) {
        host.authorize(request)
    }

    /** Estouro de prazo depois do envio vira [HostCall.Unknown]: a resposta pode ter chegado ao emissor. */
    private suspend fun <T> withDeadline(timeoutMillis: Long, block: suspend () -> HostCall<T>): HostCall<T> =
        try {
            withTimeout(timeoutMillis) { block() }
        } catch (e: TimeoutCancellationException) {
            HostCall.Unknown
        }

    private suspend fun advance(
        tx: TransactionRecord,
        to: TxState,
        change: (TransactionRecord) -> TransactionRecord = { it },
    ): TransactionRecord {
        TxTransitions.check(tx.state, to)
        val next = change(tx).copy(state = to, updatedAtMillis = services.clock.nowMillis())
        transactions.save(next)
        services.logger.event(
            "tx_state",
            "transactionId" to next.id.value,
            "operation" to next.operation.name,
            "from" to tx.state.name,
            "to" to to.name,
            "reason" to next.reason,
        )
        return next
    }

    private suspend fun failBeforeCard(tx: TransactionRecord, reason: FailureReason): PaymentOutcome {
        advance(tx, TxState.FAILED) { it.copy(reason = "CARD_WAIT_" + reasonName(reason)) }
        return outcomeFor(reason)
    }

    /** Chip recusou ou falhou sem host: fecha com "unable to go online" (TAC/IAC Default). */
    private suspend fun completeChipUnableOnline(tx: TransactionRecord) {
        val result = completeChip(HostEmvResult.UnableToGoOnline)
        if (result is KernelOutcome.Approved) {
            // Com a política de TAC-Default protetora, isso não deve acontecer. Se acontecer, é defeito a investigar.
            services.logger.event("offline_tc_after_unable_online", "transactionId" to tx.id.value)
        }
    }

    private suspend fun completeChip(result: HostEmvResult): KernelOutcome = when (val r = cards.complete(result)) {
        is Outcome.Ok -> r.value
        is Outcome.Failed -> KernelOutcome.Failed(r.reason)
    }

    /** Falha do leitor/kernel ao iniciar vira o mesmo caminho de "fim sem host" usado pelo kernel. */
    private fun kernelStart(r: Outcome<KernelStart>): KernelStart = when (r) {
        is Outcome.Ok -> r.value
        is Outcome.Failed -> KernelStart.Finished(KernelOutcome.Failed(r.reason))
    }

    private suspend fun removeCard(hooks: PaymentHooks) {
        hooks.emit(TerminalEvent.RemoveCard)
        cards.waitRemoval()
    }

    private fun receiptOf(tx: TransactionRecord): ReceiptData = ReceiptData(
        transactionId = tx.id,
        maskedPan = tx.maskedPan.orEmpty(),
        brand = tx.brand.orEmpty(),
        aid = tx.aid.orEmpty(),
        hostNsu = tx.hostNsu,
        authorizationCode = tx.authorizationCode,
        amount = tx.amount,
        currencyCode = tx.currencyCode,
        installments = tx.installments,
        type = tx.type,
        entryMode = tx.entryMode ?: EntryMode.CHIP,
        timestampMillis = tx.updatedAtMillis,
    )

    private fun outcomeFor(reason: FailureReason): PaymentOutcome = when (reason) {
        FailureReason.Cancelled -> PaymentOutcome.Cancelled
        FailureReason.Timeout -> PaymentOutcome.Failed(Failure.Timeout)
        FailureReason.CardRemoved -> PaymentOutcome.Failed(Failure.CardRemoved)
        FailureReason.CardBlocked -> PaymentOutcome.Failed(Failure.CardBlocked)
        FailureReason.PinBlocked -> PaymentOutcome.Failed(Failure.PinBlocked)
        FailureReason.CardNotSupported, FailureReason.ChipReadFailure -> PaymentOutcome.Failed(Failure.CardNotSupported)
        is FailureReason.Vendor -> PaymentOutcome.Failed(Failure.Internal(diagnosticId()))
    }

    private fun reasonName(reason: FailureReason): String = when (reason) {
        FailureReason.Cancelled -> "CANCELLED"
        FailureReason.Timeout -> "TIMEOUT"
        FailureReason.CardRemoved -> "CARD_REMOVED"
        FailureReason.CardBlocked -> "CARD_BLOCKED"
        FailureReason.PinBlocked -> "PIN_BLOCKED"
        FailureReason.CardNotSupported -> "CARD_NOT_SUPPORTED"
        FailureReason.ChipReadFailure -> "CHIP_READ_FAILURE"
        is FailureReason.Vendor -> "VENDOR"
    }

    private fun diagnosticId(): String = java.util.UUID.randomUUID().toString().take(8)

    private fun callbacks(hooks: PaymentHooks): KernelCallbacks = object : KernelCallbacks {
        override fun onEvent(event: TerminalEvent) = hooks.emit(event)

        override suspend fun selectApplication(options: List<CardApplication>): Int? = hooks.chooseApplication(options)

        /** Mostra EnterPin e lê a senha no PIN pad do terminal. A senha não passa pela API pública nem pelo app. */
        override suspend fun requestPin(attemptsLeft: Int?): String? {
            hooks.emit(TerminalEvent.EnterPin(attemptsLeft))
            return when (val read = device.readPin(attemptsLeft)) {
                is Outcome.Ok -> read.value
                is Outcome.Failed -> null
            }
        }
    }
}
