package com.acquirer.pos.tests.emv

import com.acquirer.pos.tests.testing.*

import com.acquirer.terminal.contract.emv.CvmAttempt
import com.acquirer.terminal.contract.emv.CvmContext
import com.acquirer.terminal.contract.emv.CvmFormatException
import com.acquirer.terminal.contract.emv.CvmList
import com.acquirer.terminal.contract.emv.CvmMethod
import com.acquirer.terminal.contract.emv.CvmProcessing
import com.acquirer.terminal.contract.emv.TvrBit

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** §10.5 e Annex C3: lista CVM (8E), regras CV e CVM Results (9F34). */
class CvmTest {

    private fun list(vararg rules: Pair<Int, Int>, x: Long = 10_000, y: Long = 0): CvmList {
        val bytes = ByteArray(8)
        for (i in 0 until 4) {
            bytes[i] = (x shr (8 * (3 - i))).toByte()
            bytes[4 + i] = (y shr (8 * (3 - i))).toByte()
        }
        val rulesBytes = rules.flatMap { listOf(it.first.toByte(), it.second.toByte()) }
        return CvmList.parse(bytes + rulesBytes.toByteArray())
    }

    private fun context(
        amount: Long = 5_000,
        supportsPin: Boolean = true,
        cashback: Boolean = false,
    ) = CvmContext(
        amount = amount,
        applicationCurrency = "986",
        transactionCurrency = "986",
        isUnattendedCash = false,
        isManualCash = false,
        hasCashback = cashback,
        terminalSupports = { method -> !method.isPin || supportsPin },
    )

    @Test
    fun `parses amounts X and Y and the rule list`() {
        val parsed = list(0x02 to 0x00, 0x1E to 0x00, x = 10_000, y = 50_000)
        assertEquals(10_000L, parsed.amountX)
        assertEquals(50_000L, parsed.amountY)
        assertEquals(2, parsed.rules.size)
        assertEquals(CvmMethod.SIGNATURE, CvmMethod.fromCode(parsed.rules[1].methodCode))
    }

    @Test
    fun `odd length or missing amounts are format errors`() {
        assertFailsWith<CvmFormatException> { CvmList.parse(ByteArray(9)) }
        assertFailsWith<CvmFormatException> { CvmList.parse(ByteArray(7)) }
    }

    @Test
    fun `missing CVM list means no CVM performed with 3F0000`() {
        val outcome = CvmProcessing.run(null, context()) { error("não deveria tentar") }
        assertContentEquals(byteArrayOf(0x3F, 0x00, 0x00), outcome.cvmResults)
        assertFalse(outcome.cardholderVerificationPerformed)
    }

    @Test
    fun `successful first rule ends the verification`() {
        val outcome = CvmProcessing.run(list(0x02 to 0x00), context()) { CvmAttempt.SUCCESS }
        assertTrue(outcome.successful)
        assertTrue(outcome.cardholderVerificationPerformed)
        assertContentEquals(byteArrayOf(0x02, 0x00, 0x02), outcome.cvmResults)
        assertTrue(outcome.tvrBits.isEmpty())
    }

    @Test
    fun `failed rule with b7 zero fails the verification`() {
        val outcome = CvmProcessing.run(list(0x02 to 0x00, 0x1E to 0x00), context()) { CvmAttempt.FAILED }
        assertFalse(outcome.successful)
        assertEquals(listOf(TvrBit.CARDHOLDER_VERIFICATION_NOT_SUCCESSFUL), outcome.tvrBits)
        assertContentEquals(byteArrayOf(0x02, 0x00, 0x01), outcome.cvmResults)
    }

    @Test
    fun `failed rule with b7 one continues to the next rule`() {
        // 0x42 = PIN online com b7 = 1 (aplicar a regra seguinte se falhar)
        val outcome = CvmProcessing.run(list(0x42 to 0x00, 0x1E to 0x00), context()) { method ->
            if (method == CvmMethod.ENCIPHERED_PIN_ONLINE) CvmAttempt.FAILED else CvmAttempt.SUCCESS
        }
        assertTrue(outcome.successful)
        assertContentEquals(byteArrayOf(0x1E, 0x00, 0x02), outcome.cvmResults)
    }

    @Test
    fun `unsupported PIN without pad sets the TVR bit and continues`() {
        val outcome = CvmProcessing.run(list(0x42 to 0x00, 0x1E to 0x00), context(supportsPin = false)) { CvmAttempt.SUCCESS }
        assertTrue(outcome.successful)
        assertTrue(TvrBit.PIN_REQUIRED_PAD_NOT_PRESENT in outcome.tvrBits)
    }

    @Test
    fun `unrecognised method sets the TVR bit`() {
        // 0x25 é faixa reservada a sistemas de pagamento; o terminal não reconhece.
        val outcome = CvmProcessing.run(list(0x25 to 0x00), context()) { CvmAttempt.SUCCESS }
        assertFalse(outcome.successful)
        assertTrue(TvrBit.UNRECOGNISED_CVM in outcome.tvrBits)
    }

    @Test
    fun `condition under X decides whether the rule applies`() {
        val underX = list(0x1E to 0x06, x = 10_000)
        assertTrue(CvmProcessing.run(underX, context(amount = 5_000)) { CvmAttempt.SUCCESS }.successful)

        val skipped = CvmProcessing.run(underX, context(amount = 20_000)) { CvmAttempt.SUCCESS }
        assertFalse(skipped.successful, "condição não atendida: regra ignorada e lista esgotada")
    }

    @Test
    fun `fail CVM processing stops at once`() {
        val outcome = CvmProcessing.run(list(0x00 to 0x00, 0x1E to 0x00), context()) { CvmAttempt.SUCCESS }
        assertFalse(outcome.successful)
        assertContentEquals(byteArrayOf(0x00, 0x00, 0x01), outcome.cvmResults)
    }

    @Test
    fun `no CVM required is a success`() {
        val outcome = CvmProcessing.run(list(0x1F to 0x00), context()) { CvmAttempt.FAILED }
        assertTrue(outcome.successful)
        assertContentEquals(byteArrayOf(0x1F, 0x00, 0x02), outcome.cvmResults)
    }

    @Test
    fun `condition code outside the known range is bypassed`() {
        val outcome = CvmProcessing.run(list(0x1E to 0x20), context()) { CvmAttempt.SUCCESS }
        assertFalse(outcome.successful)
    }
}
