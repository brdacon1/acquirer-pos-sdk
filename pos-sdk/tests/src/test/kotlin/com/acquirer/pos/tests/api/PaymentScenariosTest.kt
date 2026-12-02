package com.acquirer.pos.tests.api

import com.acquirer.terminal.simulator.ChipProfile

import com.acquirer.pos.sdk.*
import com.acquirer.pos.mockdata.*

import com.acquirer.pos.tests.testing.*

import com.acquirer.pos.sdk.AppSelectionAnswer
import com.acquirer.pos.sdk.PaymentEvent
import com.acquirer.pos.sdk.PaymentRequest
import com.acquirer.pos.sdk.PaymentResult
import com.acquirer.pos.sdk.SdkError
import com.acquirer.pos.sdk.TransactionStatus

import com.acquirer.terminal.contract.emv.TvrBit
import com.acquirer.terminal.contract.FailureReason
import com.acquirer.terminal.contract.Outcome
import com.acquirer.pos.modules.acquirer.domain.entity.AuthorizationResponse
import com.acquirer.pos.modules.acquirer.domain.entity.HostCall
import com.acquirer.pos.modules.payment.transaction.domain.entity.OutboxKind
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Cenários de venda pela API pública (doc §15 e §6.2). */
class PaymentScenariosTest {

    private fun approvedResponse(hostNsu: String = "9001") = AuthorizationResponse(
        approved = true,
        responseCode = "00",
        hostNsu = hostNsu,
        authorizationCode = "123456",
        issuerAuthenticationData = ByteArray(8) { 0x5A },
        issuerScripts = emptyList(),
    )

    @Test
    fun `approved sale emits events, returns a masked receipt and confirms later`() = runBlocking {
        val f = SdkFixture()
        assertIs<InitResult.Ready>(f.start())
        f.host.scriptAuthorization(HostCall.Ok(approvedResponse(hostNsu = "9001")))

        val session = f.sdk.startPayment(PaymentRequest(5_000, PaymentType.CREDIT, 1))
        val events = async { session.events.toList() }
        val receipt = assertIs<PaymentResult.Approved>(session.awaitResult()).receipt

        assertEquals("541333******0012", receipt.maskedPan)
        assertEquals("9001", receipt.hostNsu)
        assertEquals(EntryMode.CHIP, receipt.entryMode)
        assertEquals(
            listOf(PaymentEvent.WaitingCard(setOf(EntryMode.CHIP)), PaymentEvent.CardDetected(EntryMode.CHIP), PaymentEvent.Processing, PaymentEvent.RemoveCard),
            events.await(),
        )
        assertEquals(1, f.device.removalCount)

        // Valor enviado ao host é o mesmo do ARQC (invariante 5).
        assertEquals(5_000L, f.host.authorizations.single().amount)
        assertEquals(TransactionStatus.APPROVED, f.sdk.transactionStatus(receipt.transactionId)?.status)

        f.sdk.syncNow()
        assertEquals(TransactionStatus.CONFIRMED, f.sdk.transactionStatus(receipt.transactionId)?.status)
        assertEquals(1, f.host.confirmations.size)
    }

    @Test
    fun `host timeout after sending gives NotCompleted and a scheduled reversal`() = runBlocking {
        val f = SdkFixture()
        f.start()
        f.host.authorizationDelayMillis = 1_500 // maior que o hostMillis de 500 ms

        val id = assertIs<PaymentResult.NotCompleted>(f.sdk.pay()).id

        assertEquals(TransactionStatus.NOT_COMPLETED, f.sdk.transactionStatus(id)?.status)
        assertEquals(listOf(OutboxKind.REVERSAL), f.outbox.pending().map { it.kind })

        f.host.authorizationDelayMillis = 0
        f.sdk.syncNow()
        assertEquals(TransactionStatus.REVERSED, f.sdk.transactionStatus(id)?.status)
        assertEquals(id.value, f.host.reversals.single().transactionId.value)
    }

    @Test
    fun `issuer decline is final and schedules nothing`() = runBlocking {
        val f = SdkFixture()
        f.start()
        f.host.scriptAuthorization(HostCall.Ok(approvedResponse().copy(approved = false, responseCode = "51")))

        val result = assertIs<PaymentResult.Declined>(f.sdk.pay())
        assertEquals(DeclineReason.ISSUER, result.reason)
        assertTrue(f.outbox.pending().isEmpty())
        assertEquals(TransactionStatus.DECLINED, f.sdk.transactionStatus(result.id)?.status)
    }

    @Test
    fun `host approves but chip refuses after approval triggers automatic reversal`() = runBlocking {
        val f = SdkFixture(chip = ChipProfile(refusesAfterHostApproval = true))
        f.start()

        val result = assertIs<PaymentResult.Declined>(f.sdk.pay())
        assertEquals(DeclineReason.CARD, result.reason)
        assertEquals(TransactionStatus.NOT_COMPLETED, f.sdk.transactionStatus(result.id)?.status)

        f.sdk.syncNow()
        assertEquals(TransactionStatus.REVERSED, f.sdk.transactionStatus(result.id)?.status)
        assertEquals(1, f.host.reversals.size)
    }

    @Test
    fun `card removed before the second GENERATE AC is also reversed`() = runBlocking {
        val f = SdkFixture(chip = ChipProfile(removedBeforeFinalGenerateAc = true))
        f.start()

        assertIs<PaymentResult.Declined>(f.sdk.pay())
        assertEquals(1, f.outbox.pending().count { it.kind == OutboxKind.REVERSAL })
    }

    @Test
    fun `host not reached is a failure with nothing to undo`() = runBlocking {
        val f = SdkFixture()
        f.start()
        f.host.scriptAuthorization(HostCall.NotSent)

        assertEquals(SdkError.HostUnavailable, assertIs<PaymentResult.Failed>(f.sdk.pay()).error)
        assertTrue(f.outbox.pending().isEmpty())
        val last = f.transactions.all().last()
        assertEquals(TransactionStatus.FAILED, f.sdk.transactionStatus(com.acquirer.pos.sdk.TransactionId(last.id.value))?.status)
    }

    @Test
    fun `host rejection with a 4xx code declines at the host`() = runBlocking {
        val f = SdkFixture()
        f.start()
        f.host.scriptAuthorization(HostCall.Rejected("400"))

        assertEquals(DeclineReason.HOST, assertIs<PaymentResult.Declined>(f.sdk.pay()).reason)
        assertTrue(f.outbox.pending().isEmpty())
    }

    @Test
    fun `card wait timeout fails before any host call`() = runBlocking {
        val f = SdkFixture()
        f.start()
        f.device.script(Outcome.Failed(FailureReason.Timeout))

        assertEquals(SdkError.Timeout, assertIs<PaymentResult.Failed>(f.sdk.pay()).error)
        assertTrue(f.host.authorizations.isEmpty())
    }

    @Test
    fun `cancel while waiting for a card returns Cancelled without calling the host`() = runBlocking {
        val f = SdkFixture()
        f.start()
        f.device.holdNextCards(true)

        val session = f.sdk.startPayment(PaymentRequest(5_000, PaymentType.CREDIT))
        awaitWaiting(f)
        session.cancel()

        assertEquals(PaymentResult.Cancelled, session.awaitResult())
        assertTrue(f.host.authorizations.isEmpty())
    }

    @Test
    fun `a second payment while one is running gets Busy`() = runBlocking<Unit> {
        val f = SdkFixture()
        f.start()
        f.device.holdNextCards(true)

        val first = f.sdk.startPayment(PaymentRequest(5_000, PaymentType.CREDIT))
        awaitWaiting(f)
        val second = f.sdk.startPayment(PaymentRequest(7_000, PaymentType.CREDIT))

        assertEquals(SdkError.Busy, assertIs<PaymentResult.Failed>(second.awaitResult()).error)

        f.device.insertCard()
        assertIs<PaymentResult.Approved>(first.awaitResult())
    }

    @Test
    fun `invalid requests fail fast without touching the reader`() = runBlocking {
        val f = SdkFixture()
        f.start()

        assertEquals(SdkError.InvalidRequest("amount"), assertIs<PaymentResult.Failed>(f.sdk.pay(amount = 0)).error)
        assertEquals(
            SdkError.InvalidRequest("installments"),
            assertIs<PaymentResult.Failed>(f.sdk.pay(type = PaymentType.DEBIT, installments = 3)).error,
        )
        assertEquals(0, f.device.waitCount)
    }

    @Test
    fun `application selection is answered by the app`() = runBlocking {
        val f = SdkFixture(chip = ChipProfile(secondaryAidHex = TEST_SECONDARY_AID))
        f.start()

        val session = f.sdk.startPayment(PaymentRequest(5_000, PaymentType.CREDIT))
        val prompt = withTimeout(10_000) {
            session.events.first { it is PaymentEvent.SelectApplication } as PaymentEvent.SelectApplication
        }
        assertEquals(2, prompt.options.size)

        session.answer(AppSelectionAnswer(index = 1))
        val receipt = assertIs<PaymentResult.Approved>(session.awaitResult()).receipt
        assertEquals(TEST_SECONDARY_AID, receipt.aid)
    }

    @Test
    fun `cancelling during application selection ends as Cancelled`() = runBlocking {
        val f = SdkFixture(chip = ChipProfile(secondaryAidHex = TEST_SECONDARY_AID))
        f.start()

        val session = f.sdk.startPayment(PaymentRequest(5_000, PaymentType.CREDIT))
        withTimeout(10_000) { session.events.first { it is PaymentEvent.SelectApplication } }
        session.cancel()

        assertEquals(PaymentResult.Cancelled, session.awaitResult())
        assertTrue(f.host.authorizations.isEmpty())
    }

    @Test
    fun `TVR failures send the transaction online through the host`() = runBlocking {
        val f = SdkFixture(chip = ChipProfile(tvrEffects = listOf(TvrBit.CDA_FAILED)))
        f.start()

        assertIs<PaymentResult.Approved>(f.sdk.pay())
        assertEquals(1, f.host.authorizations.size)
    }

    @Test
    fun `reader reports unsupported entry mode`() = runBlocking {
        val f = SdkFixture()
        f.start()
        f.device.script(Outcome.Failed(FailureReason.CardNotSupported))

        assertEquals(SdkError.CardNotSupported, assertIs<PaymentResult.Failed>(f.sdk.pay()).error)
    }

    @Test
    fun `log lines never contain a full card number`() = runBlocking {
        val f = SdkFixture()
        f.start()
        f.sdk.pay()

        val values = f.log.flatMap { it.fields.values }
        assertTrue(values.none { it.contains("5413330000000012") })
        assertTrue(f.log.any { it.name == "tx_state" })
    }

    private suspend fun awaitWaiting(f: SdkFixture) {
        withTimeout(5_000) {
            while (f.device.waitCount == 0) kotlinx.coroutines.delay(5)
        }
    }
}
