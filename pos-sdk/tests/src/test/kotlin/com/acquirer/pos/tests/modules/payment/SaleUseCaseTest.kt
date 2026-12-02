package com.acquirer.pos.tests.modules.payment

import com.acquirer.pos.modules.payment.transaction.data.datasource.InMemoryOutboxDatasource
import com.acquirer.pos.modules.payment.terminal.data.datasource.InMemoryTerminalDatasource
import com.acquirer.pos.modules.payment.transaction.data.datasource.InMemoryTransactionDatasource

import com.acquirer.pos.tests.testing.*

import com.acquirer.pos.modules.payment.transaction.domain.usecase.DrainOutboxUseCase
import com.acquirer.pos.modules.payment.domain.entity.DeclineReason
import com.acquirer.terminal.contract.Failure
import com.acquirer.pos.modules.payment.domain.entity.PaymentHooks
import com.acquirer.pos.modules.payment.domain.entity.PaymentOutcome
import com.acquirer.pos.modules.payment.domain.entity.SaleRequest
import com.acquirer.pos.modules.payment.domain.usecase.SaleUseCase
import com.acquirer.pos.modules.payment.terminal.data.model.EmvTablesCodec
import com.acquirer.pos.modules.payment.terminal.data.model.TerminalConfigCodec
import com.acquirer.pos.modules.payment.terminal.data.repository.TerminalRepositoryImpl
import com.acquirer.pos.modules.payment.terminal.domain.entity.CoreState
import com.acquirer.pos.tests.testing.StubAcquirer
import com.acquirer.pos.tests.testing.StubCards
import com.acquirer.pos.tests.testing.StubDevice
import com.acquirer.pos.tests.testing.FixedClock
import com.acquirer.terminal.contract.EntryMode
import com.acquirer.terminal.contract.FailureReason
import com.acquirer.terminal.contract.Outcome
import com.acquirer.terminal.contract.PaymentType
import com.acquirer.terminal.contract.TransactionId
import com.acquirer.terminal.contract.kernel.HostEmvResult
import com.acquirer.terminal.contract.kernel.TerminalEvent
import com.acquirer.pos.modules.acquirer.domain.entity.HostCall
import com.acquirer.pos.modules.acquirer.domain.entity.SignedPayload
import com.acquirer.pos.modules.payment.transaction.domain.entity.OutboxItem
import com.acquirer.pos.modules.payment.transaction.domain.entity.OutboxKind
import com.acquirer.pos.modules.payment.transaction.domain.entity.TxState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/** Usecase de venda com dependências falsas: cada teste força um caminho da máquina de estados (doc §6.2). */
class SaleUseCaseTest {

    private val clock = FixedClock()
    private val services = services(clock)
    private val transactions = InMemoryTransactionDatasource()
    private val outbox = InMemoryOutboxDatasource()
    private val host = StubAcquirer()
    private val cards = StubCards(amount = 5_000)
    private val device = StubDevice()
    private val drainer = DrainOutboxUseCase(services, outbox, transactions, host)

    private fun sale(terminal: TerminalRepositoryImpl = readyTerminal(clock)) =
        SaleUseCase(services, terminal, device, transactions, host, cards, drainer)

    private fun request(amount: Long = 5_000) = SaleRequest(amount, PaymentType.CREDIT, 1, null)

    private fun hooks(events: MutableList<TerminalEvent>, cancelled: Boolean = false) = PaymentHooks(
        emit = { events += it },
        chooseApplication = { null },
        isCancelRequested = { cancelled },
    )

    @Test
    fun `approved sale is stored as approved, confirmed through the outbox and reports every step`() = runBlocking {
        val events = mutableListOf<TerminalEvent>()

        val approved = assertIs<PaymentOutcome.Approved>(sale().sale(request(), hooks(events)))

        assertEquals("541333******0012", approved.receipt.maskedPan)
        assertEquals(TxState.APPROVED, transactions.all().single().state)
        assertEquals(listOf(OutboxKind.CONFIRMATION), outbox.pending().map { it.kind })
        assertEquals(
            listOf(
                TerminalEvent.WaitingCard(setOf(EntryMode.CHIP)),
                TerminalEvent.CardDetected(EntryMode.CHIP),
                TerminalEvent.Processing,
                TerminalEvent.RemoveCard,
            ),
            events,
        )
        assertEquals(5_000L, host.authorizations.single().amount)
        assertEquals(1, cards.removals)
    }

    @Test
    fun `sale on a terminal that is not ready is refused before the reader is touched`() = runBlocking {
        val notReady = TerminalRepositoryImpl(InMemoryTerminalDatasource(), clock)

        assertEquals(Failure.NotInitialized, assertIs<PaymentOutcome.Failed>(sale(notReady).sale(request(), hooks(mutableListOf()))).failure)
        assertEquals(0, cards.waits)
    }

    @Test
    fun `sale without tables is refused with NoTables`() = runBlocking {
        val terminal = TerminalRepositoryImpl(InMemoryTerminalDatasource(), clock)
        terminal.commitConfig(SignedPayload(TerminalConfigCodec.encode(testConfig()), ByteArray(0)))
        terminal.setStatus(CoreState.READY)

        assertEquals(Failure.NoTables, assertIs<PaymentOutcome.Failed>(sale(terminal).sale(request(), hooks(mutableListOf()))).failure)
        assertEquals(0, cards.waits)
    }

    @Test
    fun `invalid amount is rejected before the reader is touched`() = runBlocking {
        val outcome = sale().sale(request(amount = 0), hooks(mutableListOf()))

        assertEquals(Failure.InvalidRequest("amount"), assertIs<PaymentOutcome.Failed>(outcome).failure)
        assertEquals(0, cards.waits)
    }

    @Test
    fun `overdue reversal blocks new sales with PendingSync`() = runBlocking {
        outbox.enqueue(OutboxItem(OutboxKind.REVERSAL, TransactionId("00000000-0000-4000-8000-000000000900"), 0, 0, clock.millis - 7_200_000, null))

        assertEquals(Failure.PendingSync, assertIs<PaymentOutcome.Failed>(sale().sale(request(), hooks(mutableListOf()))).failure)
    }

    @Test
    fun `host not reached fails with nothing to undo and the chip is closed without online approval`() = runBlocking {
        host.authorizeResult = HostCall.NotSent

        assertEquals(Failure.HostUnavailable, assertIs<PaymentOutcome.Failed>(sale().sale(request(), hooks(mutableListOf()))).failure)
        assertEquals(TxState.FAILED, transactions.all().single().state)
        assertTrue(outbox.pending().isEmpty())
        assertEquals(listOf<HostEmvResult>(HostEmvResult.UnableToGoOnline), cards.completions)
    }

    @Test
    fun `host timeout after sending gives NotCompleted and a scheduled reversal`() = runBlocking {
        host.authorizeResult = HostCall.Unknown

        val outcome = assertIs<PaymentOutcome.NotCompleted>(sale().sale(request(), hooks(mutableListOf())))

        assertEquals(TxState.PENDING_REVERSAL, transactions.get(outcome.transactionId)!!.state)
        assertEquals(listOf(OutboxKind.REVERSAL), outbox.pending().map { it.kind })
    }

    @Test
    fun `issuer decline is final and schedules nothing`() = runBlocking {
        host.authorizeResult = HostCall.Ok(approvedResponse().copy(approved = false, responseCode = "51"))

        val declined = assertIs<PaymentOutcome.Declined>(sale().sale(request(), hooks(mutableListOf())))

        assertEquals(DeclineReason.ISSUER, declined.reason)
        assertEquals(TxState.DECLINED, transactions.get(declined.transactionId)!!.state)
        assertTrue(outbox.pending().isEmpty())
    }

    @Test
    fun `chip refusing after host approval schedules an automatic reversal`() = runBlocking {
        cards.refusesAfterApproval = true

        val declined = assertIs<PaymentOutcome.Declined>(sale().sale(request(), hooks(mutableListOf())))

        assertEquals(DeclineReason.CARD, declined.reason)
        assertEquals(TxState.PENDING_REVERSAL, transactions.get(declined.transactionId)!!.state)
        assertEquals(listOf(OutboxKind.REVERSAL), outbox.pending().map { it.kind })
    }

    @Test
    fun `cancellation requested before the host call returns Cancelled without sending anything`() = runBlocking {
        val outcome = sale().sale(request(), hooks(mutableListOf(), cancelled = true))

        assertEquals(PaymentOutcome.Cancelled, outcome)
        assertTrue(host.authorizations.isEmpty())
    }

    @Test
    fun `reader failure is reported without reaching the host`() = runBlocking {
        cards.waitCardResult = Outcome.Failed(FailureReason.Timeout)

        assertEquals(Failure.Timeout, assertIs<PaymentOutcome.Failed>(sale().sale(request(), hooks(mutableListOf()))).failure)
        assertTrue(host.authorizations.isEmpty())
    }
}
