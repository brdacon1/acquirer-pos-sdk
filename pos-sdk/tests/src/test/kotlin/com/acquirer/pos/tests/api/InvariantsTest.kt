package com.acquirer.pos.tests.api

import com.acquirer.terminal.simulator.ChipProfile

import com.acquirer.pos.sdk.*
import com.acquirer.pos.mockdata.*

import com.acquirer.pos.tests.testing.*

import com.acquirer.pos.sdk.PaymentResult
import com.acquirer.pos.sdk.SdkError

import com.acquirer.pos.modules.acquirer.domain.entity.HostCall
import com.acquirer.pos.modules.acquirer.domain.entity.AuthorizationResponse
import com.acquirer.pos.modules.payment.transaction.domain.entity.TxState
import kotlinx.coroutines.runBlocking
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Invariantes do doc §6.2 sob sequências pseudoaleatórias (com semente fixa, então reproduzível).
 *
 * 1. Nenhum caminho termina com host aprovado sem APPROVED ou reversão agendada.
 * 2. Unknown nunca vira aprovado nem negado: vira NotCompleted com reversão.
 * 3. O resultado final vale pelo chip.
 * 5. O valor enviado ao host é o mesmo do pedido (o mesmo que entrou no ARQC).
 */
class InvariantsTest {

    private enum class HostBehaviour { APPROVE, DECLINE, NOT_SENT, UNKNOWN, REJECTED }

    private enum class ChipBehaviour { NORMAL, REFUSES_AFTER_APPROVAL, REMOVED_BEFORE_FINAL }

    @Test
    fun `money and state stay consistent across random host and chip failures`() = runBlocking {
        val random = Random(20261201)
        repeat(60) { iteration ->
            val host = HostBehaviour.entries.random(random)
            val chip = ChipBehaviour.entries.random(random)
            val amount = 1_000L + iteration

            val f = SdkFixture(chip = profileFor(chip))
            assertIs<InitResult.Ready>(f.start())
            f.host.scriptAuthorization(responseFor(host))

            val result = f.sdk.pay(amount = amount)
            f.sdk.syncNow()
            f.sdk.syncNow()

            // Invariante 5: o valor do host é o do pedido.
            assertEquals(amount, f.host.authorizations.single().amount)

            // Nenhum estado intermediário sobra depois que a outbox drena.
            val states = f.transactions.all().map { it.state }
            assertTrue(
                states.none { it in setOf(TxState.STARTED, TxState.CARD_READ, TxState.SENT, TxState.HOST_APPROVED, TxState.PENDING_REVERSAL, TxState.APPROVED) },
                "iteração $iteration: estado intermediário em $states",
            )

            val reversalExpected = host == HostBehaviour.UNKNOWN ||
                (host == HostBehaviour.APPROVE && chip != ChipBehaviour.NORMAL)
            assertEquals(
                if (reversalExpected) 1 else 0,
                f.host.reversals.size,
                "iteração $iteration: reversões para host=$host chip=$chip",
            )

            when (host) {
                HostBehaviour.APPROVE -> if (chip == ChipBehaviour.NORMAL) {
                    assertIs<PaymentResult.Approved>(result)
                    assertEquals(1, f.host.confirmations.size)
                } else {
                    assertEquals(DeclineReason.CARD, assertIs<PaymentResult.Declined>(result).reason)
                }
                HostBehaviour.DECLINE -> assertEquals(DeclineReason.ISSUER, assertIs<PaymentResult.Declined>(result).reason)
                HostBehaviour.NOT_SENT -> assertEquals(SdkError.HostUnavailable, assertIs<PaymentResult.Failed>(result).error)
                HostBehaviour.UNKNOWN -> assertIs<PaymentResult.NotCompleted>(result)
                HostBehaviour.REJECTED -> assertEquals(DeclineReason.HOST, assertIs<PaymentResult.Declined>(result).reason)
            }
        }
    }

    @Test
    fun `a transaction is never approved and declined at the same time`() = runBlocking {
        val f = SdkFixture()
        f.start()
        f.host.scriptAuthorization(HostCall.Unknown)
        val result = f.sdk.pay()
        assertIs<PaymentResult.NotCompleted>(result)
        assertTrue(f.transactions.all().none { it.state == TxState.APPROVED || it.state == TxState.DECLINED })
    }

    private fun profileFor(chip: ChipBehaviour) = when (chip) {
        ChipBehaviour.NORMAL -> ChipProfile()
        ChipBehaviour.REFUSES_AFTER_APPROVAL -> ChipProfile(refusesAfterHostApproval = true)
        ChipBehaviour.REMOVED_BEFORE_FINAL -> ChipProfile(removedBeforeFinalGenerateAc = true)
    }

    private fun responseFor(host: HostBehaviour): HostCall<AuthorizationResponse> = when (host) {
        HostBehaviour.APPROVE -> HostCall.Ok(
            AuthorizationResponse(true, "00", "7001", "123456", ByteArray(8), emptyList()),
        )
        HostBehaviour.DECLINE -> HostCall.Ok(
            AuthorizationResponse(false, "51", "7002", null, null, emptyList()),
        )
        HostBehaviour.NOT_SENT -> HostCall.NotSent
        HostBehaviour.UNKNOWN -> HostCall.Unknown
        HostBehaviour.REJECTED -> HostCall.Rejected("400")
    }
}
