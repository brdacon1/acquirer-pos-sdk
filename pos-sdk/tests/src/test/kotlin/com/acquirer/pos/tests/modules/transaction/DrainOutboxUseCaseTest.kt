package com.acquirer.pos.tests.modules.transaction

import com.acquirer.pos.modules.payment.transaction.data.datasource.InMemoryOutboxDatasource
import com.acquirer.pos.modules.payment.transaction.data.datasource.InMemoryTransactionDatasource

import com.acquirer.pos.tests.testing.*

import com.acquirer.pos.modules.payment.transaction.domain.usecase.DrainOutboxUseCase
import com.acquirer.pos.tests.testing.StubAcquirer
import com.acquirer.pos.tests.testing.FixedClock
import com.acquirer.terminal.contract.PaymentType
import com.acquirer.terminal.contract.TransactionId
import com.acquirer.pos.modules.acquirer.domain.entity.HostCall
import com.acquirer.pos.modules.payment.transaction.domain.entity.Operation
import com.acquirer.pos.modules.payment.transaction.domain.entity.OutboxItem
import com.acquirer.pos.modules.payment.transaction.domain.entity.OutboxKind
import com.acquirer.pos.modules.payment.transaction.domain.entity.TransactionRecord
import com.acquirer.pos.modules.payment.transaction.domain.entity.TxState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/** Drenagem da outbox (doc §11.2): ordem, backoff, dead letter e confirmação. */
class DrainOutboxUseCaseTest {

    private val clock = FixedClock()
    private val services = services(clock)
    private val transactions = InMemoryTransactionDatasource()
    private val outbox = InMemoryOutboxDatasource()
    private val host = StubAcquirer()
    private val drainer = DrainOutboxUseCase(services, outbox, transactions, host)

    private fun id(n: Int) = TransactionId("00000000-0000-4000-8000-%012d".format(n))

    private fun record(id: TransactionId, state: TxState) = TransactionRecord(
        id = id,
        operation = Operation.SALE,
        state = state,
        nsu = 1,
        type = PaymentType.CREDIT,
        amount = 1_000,
        currencyCode = "986",
        installments = 1,
        externalReference = null,
        entryMode = null,
        maskedPan = null,
        aid = null,
        brand = null,
        hostNsu = "H1",
        authorizationCode = null,
        responseCode = null,
        reason = "HOST_TIMEOUT",
        originalTransactionId = null,
        tablesVersion = 42,
        configVersion = 17,
        createdAtMillis = clock.millis,
        updatedAtMillis = clock.millis,
    )

    private fun enqueue(kind: OutboxKind, id: TransactionId) = runBlocking {
        outbox.enqueue(OutboxItem(kind, id, 0, clock.millis, clock.millis, null))
    }

    @Test
    fun `successful reversal marks the sale REVERSED and clears the outbox`() = runBlocking {
        transactions.save(record(id(1), TxState.PENDING_REVERSAL))
        enqueue(OutboxKind.REVERSAL, id(1))

        val report = drainer.drain(clock.millis)

        assertEquals(1, report.sent)
        assertEquals(TxState.REVERSED, transactions.get(id(1))!!.state)
        assertTrue(outbox.pending().isEmpty())
    }

    @Test
    fun `rejected reversal goes to dead letter and the sale keeps its state`() = runBlocking {
        transactions.save(record(id(2), TxState.PENDING_REVERSAL))
        enqueue(OutboxKind.REVERSAL, id(2))
        host.reverseResults.addLast(HostCall.Rejected("422"))

        val report = drainer.drain(clock.millis)

        assertEquals(1, report.deadLettered)
        assertTrue(outbox.pending().isEmpty())
        assertEquals(1, outbox.deadLetters().size)
        assertEquals(TxState.PENDING_REVERSAL, transactions.get(id(2))!!.state)
    }

    @Test
    fun `host not reached is retried with exponential backoff`() = runBlocking {
        transactions.save(record(id(3), TxState.PENDING_REVERSAL))
        enqueue(OutboxKind.REVERSAL, id(3))
        host.reverseResults.addLast(HostCall.NotSent)

        drainer.drain(clock.millis)

        val item = outbox.pending().single()
        assertEquals(1, item.attempts)
        assertEquals("NOT_SENT", item.lastError)
        assertEquals(clock.millis + 10_000, item.nextAttemptAtMillis)
    }

    @Test
    fun `an item inside its backoff window is not sent again`() = runBlocking {
        transactions.save(record(id(4), TxState.PENDING_REVERSAL))
        enqueue(OutboxKind.REVERSAL, id(4))
        host.reverseResults.addLast(HostCall.NotSent)
        drainer.drain(clock.millis)

        drainer.drain(clock.millis)

        assertEquals(1, host.reversals.size)
    }

    @Test
    fun `reversals are sent before confirmations`() = runBlocking {
        transactions.save(record(id(5), TxState.APPROVED))
        transactions.save(record(id(6), TxState.PENDING_REVERSAL))
        enqueue(OutboxKind.CONFIRMATION, id(5))
        enqueue(OutboxKind.REVERSAL, id(6))

        drainer.drain(clock.millis)

        assertEquals(listOf("reverse", "confirm"), host.calls)
    }

    @Test
    fun `successful confirmation marks the sale CONFIRMED`() = runBlocking {
        transactions.save(record(id(7), TxState.APPROVED))
        enqueue(OutboxKind.CONFIRMATION, id(7))

        drainer.drain(clock.millis)

        assertEquals(TxState.CONFIRMED, transactions.get(id(7))!!.state)
        assertEquals(listOf(id(7)), host.confirmations)
    }
}
