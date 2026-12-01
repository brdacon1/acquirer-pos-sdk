package com.acquirer.pos.tests.modules.transaction

import com.acquirer.pos.modules.payment.transaction.data.datasource.InMemoryOutboxDatasource
import com.acquirer.pos.modules.payment.transaction.data.datasource.InMemoryTransactionDatasource

import com.acquirer.pos.modules.acquirer.domain.entity.SignedPayload

import com.acquirer.pos.tests.testing.FixedClock

import com.acquirer.pos.tests.testing.*

import com.acquirer.terminal.system.domain.entity.CoreServices
import com.acquirer.terminal.contract.system.SystemDatasource
import com.acquirer.terminal.contract.security.LogRecord

import com.acquirer.pos.modules.payment.transaction.domain.usecase.DrainOutboxUseCase
import com.acquirer.pos.modules.payment.transaction.domain.usecase.RecoverTransactionsUseCase
import com.acquirer.terminal.contract.security.SecureLogger
import com.acquirer.terminal.contract.PaymentType
import com.acquirer.terminal.contract.TransactionId
import com.acquirer.pos.modules.acquirer.domain.entity.AuthorizationRequest
import com.acquirer.pos.modules.acquirer.domain.entity.AuthorizationResponse
import com.acquirer.pos.modules.acquirer.data.datasource.AcquirerDatasource
import com.acquirer.pos.modules.acquirer.domain.entity.BatchReconciliation
import com.acquirer.pos.modules.acquirer.domain.entity.BatchSummary
import com.acquirer.pos.modules.acquirer.domain.entity.CancellationRequest
import com.acquirer.pos.modules.acquirer.domain.entity.HostCall
import com.acquirer.pos.modules.acquirer.domain.entity.RemoteStatus
import com.acquirer.pos.modules.acquirer.domain.entity.ReversalRequest
import com.acquirer.pos.modules.payment.transaction.domain.entity.Operation
import com.acquirer.pos.modules.payment.transaction.domain.entity.OutboxKind
import com.acquirer.pos.modules.payment.transaction.domain.entity.TransactionRecord
import com.acquirer.pos.modules.payment.transaction.domain.entity.TxState
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.runBlocking

/** Recovery ao iniciar (doc §6.4), com repositórios e portas em memória. */
class RecoverTransactionsUseCaseTest {

    private val now = 1_800_000_000_000L
    private val clock = FixedClock(now)
    private val services = services(clock)
    private val host = object : AcquirerDatasource {
        override suspend fun authorize(request: AuthorizationRequest): HostCall<AuthorizationResponse> = HostCall.NotSent
        override suspend fun cancel(request: CancellationRequest): HostCall<Unit> = HostCall.NotSent
        override suspend fun confirm(transactionId: TransactionId): HostCall<Unit> = HostCall.NotSent
        override suspend fun reverse(request: ReversalRequest): HostCall<Unit> = HostCall.NotSent
        override suspend fun status(transactionId: TransactionId): HostCall<RemoteStatus> = HostCall.NotSent
        override suspend fun closeBatch(summary: BatchSummary): HostCall<BatchReconciliation> = HostCall.NotSent
        override suspend fun fetchConfig(serial: String): HostCall<SignedPayload> = HostCall.NotSent
        override suspend fun fetchEmvTables(serial: String, currentVersion: Int): HostCall<SignedPayload?> = HostCall.NotSent
        override fun verify(body: ByteArray, signature: ByteArray): Boolean = true
    }

    private fun record(id: String, operation: Operation, state: TxState) = TransactionRecord(
        id = TransactionId(id),
        operation = operation,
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
        reason = null,
        originalTransactionId = null,
        tablesVersion = 42,
        configVersion = 17,
        createdAtMillis = now,
        updatedAtMillis = now,
    )

    @Test
    fun `interrupted transactions are settled and their follow-ups are scheduled`() = runBlocking {
        val transactions = InMemoryTransactionDatasource()
        val outbox = InMemoryOutboxDatasource()
        val recovery = RecoverTransactionsUseCase(services, transactions, DrainOutboxUseCase(services, outbox, transactions, host))
        transactions.save(record("00000000-0000-4000-8000-000000000101", Operation.SALE, TxState.STARTED))
        transactions.save(record("00000000-0000-4000-8000-000000000102", Operation.SALE, TxState.SENT))
        transactions.save(record("00000000-0000-4000-8000-000000000103", Operation.SALE, TxState.APPROVED))
        transactions.save(record("00000000-0000-4000-8000-000000000104", Operation.VOID, TxState.STARTED))

        val report = recovery.run()

        assertEquals(TxState.FAILED, transactions.get(TransactionId("00000000-0000-4000-8000-000000000101"))!!.state)
        assertEquals(TxState.PENDING_REVERSAL, transactions.get(TransactionId("00000000-0000-4000-8000-000000000102"))!!.state)
        assertEquals(TxState.FAILED, transactions.get(TransactionId("00000000-0000-4000-8000-000000000104"))!!.state)
        assertEquals(TxState.APPROVED, transactions.get(TransactionId("00000000-0000-4000-8000-000000000103"))!!.state)
        assertEquals(setOf(OutboxKind.REVERSAL, OutboxKind.CONFIRMATION), outbox.pending().map { it.kind }.toSet())
        assertEquals(1, report.reversalsScheduled)
        assertEquals(1, report.confirmationsScheduled)
    }

    @Test
    fun `running recovery twice does not duplicate outbox items`() = runBlocking {
        val transactions = InMemoryTransactionDatasource()
        val outbox = InMemoryOutboxDatasource()
        val recovery = RecoverTransactionsUseCase(services, transactions, DrainOutboxUseCase(services, outbox, transactions, host))
        transactions.save(record("00000000-0000-4000-8000-000000000102", Operation.SALE, TxState.SENT))

        recovery.run()
        recovery.run()

        assertEquals(1, outbox.pending().size)
    }
}
