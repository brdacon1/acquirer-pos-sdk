package com.acquirer.pos.tests.emv

import com.acquirer.pos.tests.testing.*

import com.acquirer.terminal.contract.emv.Bcd
import com.acquirer.terminal.contract.emv.CryptogramInfoData
import com.acquirer.terminal.contract.emv.CryptogramType
import com.acquirer.terminal.contract.emv.Hex
import com.acquirer.terminal.contract.emv.OnlineDataValidator
import com.acquirer.terminal.contract.emv.Tag
import com.acquirer.terminal.contract.emv.Tags
import com.acquirer.terminal.contract.emv.Tlv
import com.acquirer.terminal.contract.emv.TlvNode

import com.acquirer.pos.modules.payment.terminal.data.model.EmvTablesCodec
import com.acquirer.pos.modules.payment.terminal.data.model.InvalidPayloadException
import com.acquirer.pos.modules.payment.terminal.domain.entity.AidConfig
import com.acquirer.pos.modules.payment.terminal.domain.entity.CapkConfig
import com.acquirer.pos.modules.payment.terminal.domain.entity.EmvTables
import java.security.MessageDigest
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Invariantes 4 e 5 do §6.2 (DE 55 íntegro e valor igual ao ARQC), e formato das tabelas assinadas. */
class OnlineDataAndTablesTest {

    private val amount = 5_000L

    private fun validEmvData(
        amountOnChip: Long = amount,
        currency: String = "0986",
        cid: Int = CryptogramInfoData.encode(CryptogramType.ARQC),
        extra: List<TlvNode> = emptyList(),
        omit: Tag? = null,
    ): ByteArray {
        val nodes = mutableListOf(
            TlvNode.primitive(Tags.APPLICATION_CRYPTOGRAM, ByteArray(8) { 1 }),
            TlvNode.primitive(Tags.CRYPTOGRAM_INFORMATION_DATA, byteArrayOf(cid.toByte())),
            TlvNode.primitive(Tags.ATC, byteArrayOf(0, 1)),
            TlvNode.primitive(Tags.UNPREDICTABLE_NUMBER, ByteArray(4) { 2 }),
            TlvNode.primitive(Tags.TVR, ByteArray(5)),
            TlvNode.primitive(Tags.TRANSACTION_DATE, Hex.decode("261201")),
            TlvNode.primitive(Tags.TRANSACTION_TYPE, Hex.decode("00")),
            TlvNode.primitive(Tags.AMOUNT_AUTHORISED, Bcd.encode(amountOnChip, 6)),
            TlvNode.primitive(Tags.TRANSACTION_CURRENCY, Hex.decode(currency)),
            TlvNode.primitive(Tags.AIP, Hex.decode("5800")),
            TlvNode.primitive(Tags.ISSUER_APPLICATION_DATA, ByteArray(8) { 3 }),
            TlvNode.primitive(Tags.TERMINAL_COUNTRY_CODE, Hex.decode("0076")),
            TlvNode.primitive(Tags.TERMINAL_CAPABILITIES, Hex.decode("E0F8C8")),
        )
        nodes.removeAll { it.tag == omit }
        nodes += extra
        return Tlv.encode(nodes)
    }

    @Test
    fun `valid online data has no issues`() {
        assertEquals(emptyList(), OnlineDataValidator.validate(validEmvData(), amount, "986"))
    }

    @Test
    fun `amount on the chip must equal the request amount`() {
        val issues = OnlineDataValidator.validate(validEmvData(amountOnChip = 4_999), amount, "986")
        assertTrue(issues.any { it.code == "AMOUNT_MISMATCH" })
    }

    @Test
    fun `currency on the chip must equal the request currency`() {
        val issues = OnlineDataValidator.validate(validEmvData(currency = "0840"), amount, "986")
        assertTrue(issues.any { it.code == "CURRENCY_MISMATCH" })
    }

    @Test
    fun `chip must have asked for ARQC`() {
        val tc = CryptogramInfoData.encode(CryptogramType.TC)
        val issues = OnlineDataValidator.validate(validEmvData(cid = tc), amount, "986")
        assertEquals(listOf("NOT_ARQC"), issues.map { it.code })
    }

    @Test
    fun `missing required tag is reported by tag number`() {
        val issues = OnlineDataValidator.validate(validEmvData(omit = Tags.TVR), amount, "986")
        assertTrue(issues.any { it.code == "MISSING" && it.tag == "95" })
    }

    @Test
    fun `PAN and track data never travel to the host`() {
        val pan = TlvNode.primitive(Tags.PAN, Hex.decode("5413330000000012"))
        val issues = OnlineDataValidator.validate(validEmvData(extra = listOf(pan)), amount, "986")
        assertTrue(issues.any { it.code == "FORBIDDEN" && it.tag == "5A" })
    }

    @Test
    fun `fixed field sizes follow Annex A`() {
        val wrongTvr = Tlv.encode(
            Tlv.decode(validEmvData()).map { if (it.tag == Tags.TVR) TlvNode.primitive(Tags.TVR, ByteArray(4)) else it },
        )
        assertTrue(OnlineDataValidator.validate(wrongTvr, amount, "986").any { it.code == "BAD_LENGTH" && it.tag == "95" })
    }

    @Test
    fun `malformed TLV is reported without exposing content`() {
        val issues = OnlineDataValidator.validate(byteArrayOf(0x9F.toByte(), 0x26), amount, "986")
        assertEquals(listOf("TLV_MALFORMED"), issues.map { it.code })
    }

}
