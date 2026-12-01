package com.acquirer.pos.tests.modules.terminal

import com.acquirer.pos.tests.testing.*

import com.acquirer.terminal.contract.emv.Hex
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

/** Tabelas EMV do backend: codec, checksum de CAPK e rejeição de payload inválido (módulo terminal). */
class EmvTablesTest {

    private fun capk(modulus: ByteArray, checksum: ByteArray? = null): CapkConfig {
        val rid = Hex.decode("A000000004")
        val exponent = Hex.decode("03")
        val digest = MessageDigest.getInstance("SHA-1")
        digest.update(rid)
        digest.update(0xEF.toByte())
        digest.update(modulus)
        digest.update(exponent)
        return CapkConfig(
            rid = rid,
            index = 0xEF,
            modulus = modulus,
            exponent = exponent,
            expiration = LocalDate.of(2030, 12, 31),
            checksum = checksum ?: digest.digest(),
        )
    }

    @Test
    fun `CAPK checksum is SHA-1 over RID, index, modulus and exponent`() {
        val modulus = ByteArray(128) { (it + 7).toByte() }
        assertTrue(capk(modulus).checksumMatches())
        assertFalse(capk(modulus, checksum = ByteArray(20)).checksumMatches())
    }

    @Test
    fun `EMV tables round trip through the TLV codec`() {
        val tables = EmvTables(
            version = 42,
            aids = listOf(
                AidConfig(
                    aid = Hex.decode("A0000000041010"),
                    brand = "MASTERCARD",
                    floorLimit = 0,
                    tacDenial = ByteArray(5),
                    tacOnline = ByteArray(5) { 0xFF.toByte() },
                    tacDefault = ByteArray(5) { 0xFF.toByte() },
                ),
            ),
            capks = listOf(capk(ByteArray(128) { 9 })),
        )
        val decoded = EmvTablesCodec.decode(EmvTablesCodec.encode(tables))

        assertEquals(42, decoded.version)
        assertEquals("MASTERCARD", decoded.aids.single().brand)
        assertContentEquals(tables.aids.single().tacOnline, decoded.aids.single().tacOnline)
        assertEquals(LocalDate.of(2030, 12, 31), decoded.capks.single().expiration)
        assertTrue(decoded.capks.single().checksumMatches())
    }

    @Test
    fun `payload without the root template is rejected`() {
        assertFailsWith<InvalidPayloadException> { EmvTablesCodec.decode(Hex.decode("5A0101")) }
        assertFailsWith<InvalidPayloadException> { EmvTablesCodec.decode(byteArrayOf(0x70)) }
    }
}
