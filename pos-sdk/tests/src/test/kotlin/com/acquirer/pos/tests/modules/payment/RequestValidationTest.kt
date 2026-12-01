package com.acquirer.pos.tests.modules.payment

import com.acquirer.pos.tests.testing.*

import com.acquirer.terminal.contract.Failure
import com.acquirer.pos.modules.payment.domain.entity.SaleRequest
import com.acquirer.pos.modules.payment.domain.usecase.RequestValidation
import com.acquirer.pos.modules.payment.terminal.domain.entity.Limits
import com.acquirer.pos.modules.payment.terminal.domain.entity.MerchantInfo
import com.acquirer.pos.modules.payment.terminal.domain.entity.TerminalConfig
import com.acquirer.pos.modules.payment.terminal.domain.entity.Timeouts
import com.acquirer.terminal.contract.PaymentType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/** Validação do pedido de venda, na fachada e antes de tocar no hardware (doc §3.3). */
class RequestValidationTest {

    private val config = TerminalConfig(
        version = 17,
        merchant = MerchantInfo("Loja Teste", "12345678000199", "5411"),
        enabledTypes = setOf(PaymentType.CREDIT, PaymentType.DEBIT),
        limits = Limits(maxAmount = 1_000_000, maxInstallments = 12),
        timeouts = Timeouts(cardMillis = 30_000, pinMillis = 30_000, hostMillis = 30_000),
        forceOnline = true,
        offlineApprovalAllowed = false,
        pendingReversalMaxAgeMillis = 3_600_000,
        minSdkVersion = "0.1.0",
        terminalCountryCode = "076",
        emvApplicationVersion = 1,
    )

    @Test
    fun `request validation fails fast with the field name`() {
        fun check(request: SaleRequest) = RequestValidation.validate(request, config)

        assertIs<Failure.InvalidRequest>(check(SaleRequest(0, PaymentType.CREDIT, 1, null)))
        assertEquals(Failure.InvalidRequest("amount"), check(SaleRequest(1_000_001, PaymentType.CREDIT, 1, null)))
        assertEquals(Failure.InvalidRequest("type"), check(SaleRequest(100, PaymentType.VOUCHER, 1, null)))
        assertEquals(Failure.InvalidRequest("installments"), check(SaleRequest(100, PaymentType.DEBIT, 2, null)))
        assertEquals(Failure.InvalidRequest("installments"), check(SaleRequest(100, PaymentType.CREDIT, 13, null)))
        assertEquals(Failure.InvalidRequest("externalReference"), check(SaleRequest(100, PaymentType.CREDIT, 1, "x".repeat(65))))
        assertNull(check(SaleRequest(100, PaymentType.CREDIT, 12, "pedido-1")))
    }
}
