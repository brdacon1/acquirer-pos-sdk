package com.acquirer.pos.tests.modules.terminal

import com.acquirer.pos.modules.payment.terminal.domain.usecase.isVersionAtLeast

import com.acquirer.pos.tests.testing.*

import com.acquirer.pos.modules.payment.terminal.data.model.InvalidConfigException
import com.acquirer.pos.modules.payment.terminal.data.model.InvalidPayloadException
import com.acquirer.pos.modules.payment.terminal.data.model.TerminalConfigCodec
import com.acquirer.pos.modules.payment.terminal.domain.entity.Limits
import com.acquirer.pos.modules.payment.terminal.domain.entity.MerchantInfo
import com.acquirer.pos.modules.payment.terminal.domain.entity.TerminalConfig
import com.acquirer.pos.modules.payment.terminal.domain.entity.Timeouts
import com.acquirer.terminal.contract.PaymentType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Codec da configuração assinada e regra de versão mínima (módulo terminal). */
class TerminalConfigTest {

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
    fun `terminal config round trips through the signed payload format`() {
        assertEquals(config, TerminalConfigCodec.decode(TerminalConfigCodec.encode(config)))
    }

    @Test
    fun `config without enabled payment types is invalid`() {
        val none = config.copy(enabledTypes = emptySet())
        assertFailsWith<InvalidConfigException> { TerminalConfigCodec.decode(TerminalConfigCodec.encode(none)) }
    }

    @Test
    fun `garbage config payload is rejected`() {
        assertFailsWith<InvalidPayloadException> { TerminalConfigCodec.decode(byteArrayOf(0x01, 0x02)) }
    }

    @Test
    fun `version comparison is numeric`() {
        assertTrue(isVersionAtLeast("0.1.0", "0.1.0"))
        assertTrue(isVersionAtLeast("0.2.0", "0.1.5"))
        assertTrue(isVersionAtLeast("1.0", "0.9.9"))
        assertFalse(isVersionAtLeast("0.0.9", "0.1.0"))
        assertFalse(isVersionAtLeast("0.1.9", "0.10.0"))
    }
}
