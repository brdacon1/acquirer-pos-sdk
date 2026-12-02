package com.acquirer.pos.tests.api

import com.acquirer.pos.modules.payment.terminal.data.model.TerminalConfigCodec

import com.acquirer.pos.sdk.*
import com.acquirer.pos.mockdata.*

import com.acquirer.pos.tests.testing.*

import com.acquirer.pos.sdk.BatchResult
import com.acquirer.pos.sdk.PaymentResult
import com.acquirer.pos.sdk.SdkError
import com.acquirer.pos.sdk.SdkState
import com.acquirer.pos.sdk.TransactionStatus

import com.acquirer.terminal.contract.device.IntegrityVerdict

import com.acquirer.pos.modules.payment.terminal.data.model.EmvTablesCodec
import com.acquirer.pos.modules.acquirer.domain.entity.HostCall
import com.acquirer.pos.modules.acquirer.domain.entity.RemoteStatus
import com.acquirer.pos.modules.acquirer.domain.entity.SignedPayload
import com.acquirer.pos.modules.payment.transaction.domain.entity.Operation
import com.acquirer.pos.modules.payment.transaction.domain.entity.OutboxKind
import com.acquirer.pos.modules.payment.transaction.domain.entity.TransactionRecord
import com.acquirer.pos.modules.payment.transaction.domain.entity.TxState
import kotlinx.coroutines.runBlocking
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Ciclo de vida do terminal: inicialização, verificação de assinatura, recovery, outbox, void e lote. */
class LifecycleScenariosTest {

    private fun seeded(f: SdkFixture, id: String, state: TxState, operation: Operation = Operation.SALE, amount: Long = 1_000) {
        val now = f.clock.nowMillis()
        runBlocking {
            f.transactions.save(
                TransactionRecord(
                    id = com.acquirer.terminal.contract.TransactionId(id),
                    operation = operation,
                    state = state,
                    nsu = f.transactions.nextNsu(),
                    type = com.acquirer.terminal.contract.PaymentType.CREDIT,
                    amount = amount,
                    currencyCode = "986",
                    installments = 1,
                    externalReference = null,
                    entryMode = null,
                    maskedPan = "541333******0012",
                    aid = TEST_AID,
                    brand = "MASTERCARD",
                    hostNsu = "H-$id",
                    authorizationCode = "123456",
                    responseCode = "00",
                    reason = null,
                    originalTransactionId = null,
                    tablesVersion = 42,
                    configVersion = 17,
                    createdAtMillis = now,
                    updatedAtMillis = now,
                ),
            )
        }
    }

    @Test
    fun `operations before initialize are refused`() = runBlocking {
        val f = SdkFixture()
        assertEquals(SdkError.NotInitialized, assertIs<PaymentResult.Failed>(f.sdk.pay()).error)
        assertEquals(SdkState.NOT_INITIALIZED, f.sdk.state.value)
    }

    @Test
    fun `initialize is idempotent and reaches READY`() = runBlocking {
        val f = SdkFixture()
        f.publish()
        val first = f.sdk.initialize()
        val second = f.sdk.initialize()

        assertIs<InitResult.Ready>(first)
        assertEquals(first, second)
        assertEquals(SdkState.READY, f.sdk.state.value)
        assertEquals(42, f.sdk.diagnostics().tablesVersion)
        assertEquals(17, f.sdk.diagnostics().configVersion)
    }

    @Test
    fun `compromised environment blocks the terminal`() = runBlocking {
        val f = SdkFixture()
        f.device.integrityVerdict = IntegrityVerdict.Compromised("ROOT_DETECTED")
        f.publish()

        assertEquals(InitResult.Blocked("ROOT_DETECTED"), f.sdk.initialize())
        assertEquals(SdkState.BLOCKED, f.sdk.state.value)
        assertEquals(SdkError.TerminalBlocked, assertIs<PaymentResult.Failed>(f.sdk.pay()).error)
    }

    @Test
    fun `SDK older than the minimum from config blocks the terminal`() = runBlocking {
        val f = SdkFixture(config = testConfig(minSdkVersion = "9.0.0"))
        assertEquals(InitResult.Blocked("SDK_VERSION_BLOCKED"), f.start())
    }

    @Test
    fun `missing tables let the terminal start but not sell`() = runBlocking {
        val f = SdkFixture()
        f.host.publishConfig(com.acquirer.pos.modules.payment.terminal.data.model.TerminalConfigCodec.encode(f.config))
        val ready = assertIs<InitResult.Ready>(f.sdk.initialize())

        assertTrue("NO_TABLES" in ready.warnings)
        assertEquals(SdkError.NoTables, assertIs<PaymentResult.Failed>(f.sdk.pay()).error)
    }

    @Test
    fun `tampered tables keep the last valid version`() = runBlocking<Unit> {
        val f = SdkFixture()
        f.start()

        val body = EmvTablesCodec.encode(testTables(version = 43))
        f.host.publishRawTables(SignedPayload(body, ByteArray(32)), version = 43)
        val report = f.sdk.syncNow()

        assertTrue("TABLES_INVALID_SIGNATURE" in report.warnings)
        assertEquals(42, f.sdk.diagnostics().tablesVersion)
        assertIs<PaymentResult.Approved>(f.sdk.pay())
    }

    @Test
    fun `expired and badly checksummed CAPKs are not loaded and raise warnings`() = runBlocking {
        val expired = testTables(capks = listOf(testCapk(expiration = LocalDate.of(2020, 1, 1))))
        val badChecksum = testTables(capks = listOf(testCapk(checksumOk = false)))

        val expiredFixture = SdkFixture(tables = expired)
        expiredFixture.publish(tables = expired)
        assertTrue("CAPK_EXPIRED" in assertIs<InitResult.Ready>(expiredFixture.sdk.initialize()).warnings)

        val badFixture = SdkFixture(tables = badChecksum)
        badFixture.publish(tables = badChecksum)
        assertTrue("CAPK_BAD_CHECKSUM" in assertIs<InitResult.Ready>(badFixture.sdk.initialize()).warnings)
    }

    @Test
    fun `CAPK close to expiry raises an alert but stays usable`() = runBlocking {
        val soon = testTables(capks = listOf(testCapk(expiration = LocalDate.of(2026, 12, 20))))
        val f = SdkFixture(tables = soon)
        f.publish(tables = soon)
        assertTrue("CAPK_EXPIRING" in assertIs<InitResult.Ready>(f.sdk.initialize()).warnings)
    }

    @Test
    fun `recovery resolves transactions interrupted by a crash`() = runBlocking {
        val f = SdkFixture()
        seeded(f, "00000000-0000-4000-8000-000000000101", TxState.STARTED)
        seeded(f, "00000000-0000-4000-8000-000000000102", TxState.SENT)
        seeded(f, "00000000-0000-4000-8000-000000000103", TxState.APPROVED)
        f.publish()
        f.sdk.initialize()

        assertEquals(TransactionStatus.FAILED, f.sdk.transactionStatus(TransactionId("00000000-0000-4000-8000-000000000101"))?.status)
        assertEquals(TransactionStatus.NOT_COMPLETED, f.sdk.transactionStatus(TransactionId("00000000-0000-4000-8000-000000000102"))?.status)
        assertEquals(
            setOf(OutboxKind.REVERSAL, OutboxKind.CONFIRMATION),
            f.outbox.pending().map { it.kind }.toSet(),
        )

        f.sdk.syncNow()
        assertEquals(TransactionStatus.REVERSED, f.sdk.transactionStatus(TransactionId("00000000-0000-4000-8000-000000000102"))?.status)
        assertEquals(TransactionStatus.CONFIRMED, f.sdk.transactionStatus(TransactionId("00000000-0000-4000-8000-000000000103"))?.status)
    }

    @Test
    fun `overdue reversal blocks new sales until it is resolved`() = runBlocking<Unit> {
        val f = SdkFixture(config = testConfig(pendingReversalMaxAgeMillis = 1_000))
        f.start()
        f.host.authorizationDelayMillis = 1_500
        assertIs<PaymentResult.NotCompleted>(f.sdk.pay())

        f.host.authorizationDelayMillis = 0
        f.clock.advance(5_000)
        assertEquals(SdkError.PendingSync, assertIs<PaymentResult.Failed>(f.sdk.pay()).error)

        f.sdk.syncNow()
        assertIs<PaymentResult.Approved>(f.sdk.pay())
    }

    @Test
    fun `failed reversal backs off and is retried later`() = runBlocking {
        val f = SdkFixture()
        f.start()
        f.host.authorizationDelayMillis = 1_500
        assertIs<PaymentResult.NotCompleted>(f.sdk.pay())
        f.host.authorizationDelayMillis = 0
        f.host.scriptReversal(HostCall.NotSent)

        f.sdk.syncNow()
        assertEquals(1, f.host.reversals.size)
        assertEquals(1, f.outbox.pending().size)

        // Ainda dentro do backoff: nada é reenviado.
        f.sdk.syncNow()
        assertEquals(1, f.host.reversals.size)

        f.clock.advance(60_000)
        f.sdk.syncNow()
        assertEquals(2, f.host.reversals.size)
        assertTrue(f.outbox.pending().isEmpty())
    }

    @Test
    fun `host rejecting a reversal moves it to dead letter`() = runBlocking {
        val f = SdkFixture()
        f.start()
        f.host.authorizationDelayMillis = 1_500
        assertIs<PaymentResult.NotCompleted>(f.sdk.pay())
        f.host.authorizationDelayMillis = 0
        f.host.scriptReversal(HostCall.Rejected("422"))

        f.sdk.syncNow()
        assertEquals(1, f.sdk.diagnostics().deadLetters)
        assertTrue(f.outbox.pending().isEmpty())
    }

    @Test
    fun `approved sale can be voided and the original is marked voided`() = runBlocking {
        val f = SdkFixture()
        f.start()
        val receipt = assertIs<PaymentResult.Approved>(f.sdk.pay()).receipt
        f.sdk.syncNow()

        val session = f.sdk.startCancellation(CancellationRequest(receipt.transactionId))
        assertIs<PaymentResult.Approved>(session.awaitResult())

        assertEquals(TransactionStatus.VOIDED, f.sdk.transactionStatus(receipt.transactionId)?.status)
        assertEquals(1, f.host.cancellations.size)
    }

    @Test
    fun `only confirmed sales can be voided`() = runBlocking {
        val f = SdkFixture()
        f.start()
        seeded(f, "00000000-0000-4000-8000-000000000201", TxState.APPROVED)

        val result = f.sdk.startCancellation(CancellationRequest(TransactionId("00000000-0000-4000-8000-000000000201"))).awaitResult()
        assertEquals(SdkError.InvalidRequest("state"), assertIs<PaymentResult.Failed>(result).error)
    }

    @Test
    fun `void with an unknown answer is settled by asking the host`() = runBlocking {
        val f = SdkFixture()
        f.start()
        val receipt = assertIs<PaymentResult.Approved>(f.sdk.pay()).receipt
        f.sdk.syncNow()

        f.host.scriptCancel(HostCall.Unknown)
        f.host.scriptStatus(HostCall.Ok(RemoteStatus.CANCELLED))
        assertIs<PaymentResult.Approved>(f.sdk.startCancellation(CancellationRequest(receipt.transactionId)).awaitResult())
        assertEquals(TransactionStatus.VOIDED, f.sdk.transactionStatus(receipt.transactionId)?.status)
    }

    @Test
    fun `host rejecting a void leaves the sale confirmed`() = runBlocking {
        val f = SdkFixture()
        f.start()
        val receipt = assertIs<PaymentResult.Approved>(f.sdk.pay()).receipt
        f.sdk.syncNow()

        f.host.scriptCancel(HostCall.Rejected("409"))
        assertEquals(
            DeclineReason.HOST,
            assertIs<PaymentResult.Declined>(f.sdk.startCancellation(CancellationRequest(receipt.transactionId)).awaitResult()).reason,
        )
        assertEquals(TransactionStatus.CONFIRMED, f.sdk.transactionStatus(receipt.transactionId)?.status)
    }

    @Test
    fun `closing the batch sums confirmed sales minus voids`() = runBlocking {
        val f = SdkFixture()
        f.start()
        val first = assertIs<PaymentResult.Approved>(f.sdk.pay(amount = 5_000)).receipt
        assertIs<PaymentResult.Approved>(f.sdk.pay(amount = 7_000))
        f.sdk.syncNow()
        assertIs<PaymentResult.Approved>(f.sdk.startCancellation(CancellationRequest(first.transactionId)).awaitResult())

        // Duas vendas aprovadas e um cancelamento: 5.000 + 7.000 - 5.000 = 7.000 em 3 itens.
        val batch = assertIs<BatchResult.Closed>(f.sdk.closeBatch())
        assertEquals(3, batch.count)
        assertEquals(7_000L, batch.totalAmount)
        assertTrue(batch.accepted)
    }

    @Test
    fun `batch is refused while reversals are pending`() = runBlocking {
        val f = SdkFixture()
        f.start()
        f.host.authorizationDelayMillis = 1_500
        assertIs<PaymentResult.NotCompleted>(f.sdk.pay())
        f.host.authorizationDelayMillis = 0

        assertEquals(BatchResult.Refused(SdkError.PendingSync), f.sdk.closeBatch())
    }

    @Test
    fun `shutdown returns the terminal to NOT_INITIALIZED`() = runBlocking {
        val f = SdkFixture()
        f.start()
        f.sdk.shutdown()
        assertEquals(SdkState.NOT_INITIALIZED, f.sdk.state.value)
    }

    @Test
    fun `sync picks up a newer config version from the backend`() = runBlocking<Unit> {
        val f = SdkFixture()
        f.start()
        f.host.publishConfig(com.acquirer.pos.modules.payment.terminal.data.model.TerminalConfigCodec.encode(testConfig(version = 18)))

        val report = f.sdk.syncNow()
        assertEquals(18, report.configVersion)
        assertNotNull(f.sdk.diagnostics().lastSyncMillis)
    }
}
