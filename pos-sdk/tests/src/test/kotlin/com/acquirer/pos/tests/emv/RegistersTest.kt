package com.acquirer.pos.tests.emv

import com.acquirer.pos.tests.testing.*

import com.acquirer.terminal.contract.emv.ActionCode
import com.acquirer.terminal.contract.emv.ActionCodeSet
import com.acquirer.terminal.contract.emv.Hex
import com.acquirer.terminal.contract.emv.Tsi
import com.acquirer.terminal.contract.emv.TsiBit
import com.acquirer.terminal.contract.emv.Tvr
import com.acquirer.terminal.contract.emv.TvrBit

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Annex C5 e C6: posição exata dos bits da TVR e da TSI. */
class RegistersTest {

    @Test
    fun `TVR bit positions follow Annex C5`() {
        // Byte 1, b7: SDA failed = 0x40
        assertEquals("4000000000", tvrWith(TvrBit.SDA_FAILED))
        // Byte 4, b8: transaction exceeds floor limit = 0x80
        assertEquals("0000008000", tvrWith(TvrBit.TRANSACTION_EXCEEDS_FLOOR_LIMIT))
        // Byte 4, b4: merchant forced transaction online = 0x08
        assertEquals("0000000800", tvrWith(TvrBit.MERCHANT_FORCED_ONLINE))
        // Byte 5, b8: default TDOL used = 0x80
        assertEquals("0000000080", tvrWith(TvrBit.DEFAULT_TDOL_USED))
    }

    @Test
    fun `TVR starts empty and records activated bits`() {
        val tvr = Tvr()
        assertEquals("0000000000", tvr.toHex())
        tvr.set(TvrBit.NEW_CARD)
        tvr.set(TvrBit.EXPIRED_APPLICATION)
        assertEquals(listOf(TvrBit.EXPIRED_APPLICATION, TvrBit.NEW_CARD), tvr.activeBits())
    }

    @Test
    fun `TSI bit positions follow Annex C6`() {
        val tsi = Tsi()
        tsi.set(TsiBit.TERMINAL_RISK_MANAGEMENT_PERFORMED)
        assertEquals("0800", tsi.toHex())
        assertTrue(tsi.isSet(TsiBit.TERMINAL_RISK_MANAGEMENT_PERFORMED))
    }

    @Test
    fun `action codes intersect with TVR bits`() {
        val tvr = Tvr()
        tvr.set(TvrBit.CDA_FAILED)
        val onlyCda = ActionCode.of(Tvr().also { it.set(TvrBit.CDA_FAILED) }.toBytes())
        val onlyNew = ActionCode.of(Tvr().also { it.set(TvrBit.NEW_CARD) }.toBytes())
        assertTrue(tvr.intersects(onlyCda.mask))
        assertFalse(tvr.intersects(onlyNew.mask))
    }

    @Test
    fun `issuer defaults follow section 10 7`() {
        val issuer = ActionCodeSet.issuerDefaults()
        assertEquals("0000000000", issuer.denial.mask.toHex())
        assertEquals("FFFFFFFFFF", issuer.online.mask.toHex())
        assertEquals("FFFFFFFFFF", issuer.default.mask.toHex())
        assertEquals("0000000000", ActionCodeSet.terminalDefaults().online.mask.toHex())
    }

    @Test
    fun `Tvr from bytes requires five bytes`() {
        assertEquals("0102030405", Tvr.fromBytes(Hex.decode("0102030405")).toHex())
        kotlin.test.assertFailsWith<IllegalArgumentException> { Tvr.fromBytes(ByteArray(4)) }
    }

    private fun tvrWith(bit: TvrBit): String = Tvr().also { it.set(bit) }.toHex()
}
