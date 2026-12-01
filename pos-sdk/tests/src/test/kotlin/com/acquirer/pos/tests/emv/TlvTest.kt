package com.acquirer.pos.tests.emv

import com.acquirer.pos.tests.testing.*

import com.acquirer.terminal.contract.emv.Hex
import com.acquirer.terminal.contract.emv.Tag
import com.acquirer.terminal.contract.emv.Tags
import com.acquirer.terminal.contract.emv.Tlv
import com.acquirer.terminal.contract.emv.TlvException
import com.acquirer.terminal.contract.emv.TlvNode

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Annex B: BER-TLV (tags, length, valor e templates). */
class TlvTest {

    private fun hex(value: String) = Hex.decode(value)

    @Test
    fun `decodes multi-byte and single-byte tags`() {
        // 9F26 (8 bytes) seguido de 5A (2 bytes)
        val nodes = Tlv.decode(hex("9F2608" + "1122334455667788" + "5A021234"))

        assertEquals(listOf("9F26", "5A"), nodes.map { it.tag.hex })
        assertEquals("1122334455667788", Hex.encode(nodes[0].value))
        assertEquals("1234", Hex.encode(nodes[1].value))
    }

    @Test
    fun `reads long-form lengths 0x81 and 0x82`() {
        val short = Tlv.encode(listOf(TlvNode.primitive(Tag("8F"), ByteArray(200))))
        assertEquals("8F81C8", Hex.encode(short).take(6))
        assertEquals(200, Tlv.decode(short)[0].value.size)

        val long = Tlv.encode(listOf(TlvNode.primitive(Tag("8F"), ByteArray(300))))
        assertEquals("8F82012C", Hex.encode(long).take(8))
        assertEquals(300, Tlv.decode(long)[0].value.size)
    }

    @Test
    fun `template children are decoded and found recursively`() {
        val amount = TlvNode.primitive(Tags.AMOUNT_AUTHORISED, Hex.decode("000000005000"))
        val template = TlvNode.template(Tag("70"), listOf(amount))
        val encoded = Tlv.encode(listOf(template))

        val decoded = Tlv.decode(encoded)
        assertTrue(decoded[0].tag.isConstructed)
        assertEquals("000000005000", Hex.encode(Tlv.find(decoded, Tags.AMOUNT_AUTHORISED)!!.value))
    }

    @Test
    fun `skips 0x00 padding between objects`() {
        val nodes = Tlv.decode(hex("00005A01AB00"))
        assertEquals(1, nodes.size)
        assertEquals("AB", Hex.encode(nodes[0].value))
    }

    @Test
    fun `round trip keeps the same bytes`() {
        val original = "70" + "0E" + "9F0206000000005000" + "5F2A02" + "0986"
        val nodes = Tlv.decode(hex(original))
        assertEquals(original, Hex.encode(Tlv.encode(nodes)))
    }

    @Test
    fun `rejects truncated value`() {
        assertFailsWith<TlvException> { Tlv.decode(hex("5A05AB")) }
    }

    @Test
    fun `rejects missing length`() {
        assertFailsWith<TlvException> { Tlv.decode(hex("5A")) }
    }

    @Test
    fun `rejects indefinite length`() {
        assertFailsWith<TlvException> { Tlv.decode(hex("5A80")) }
    }

    @Test
    fun `rejects non-minimal long-form length`() {
        assertFailsWith<TlvException> { Tlv.decode(hex("5A8105AB")) }
    }

    @Test
    fun `rejects nesting deeper than the limit`() {
        var node = TlvNode.primitive(Tag("5A"), byteArrayOf(1))
        repeat(Tlv.MAX_DEPTH + 1) { node = TlvNode.template(Tag("70"), listOf(node)) }
        val encoded = Tlv.encode(listOf(node))
        assertFailsWith<TlvException> { Tlv.decode(encoded) }
    }

    @Test
    fun `tag construction bit decides template or primitive`() {
        assertTrue(Tag("70").isConstructed)
        assertTrue(Tag("A1").isConstructed)
        assertFalse(Tag("9F26").isConstructed)
        assertFalse(Tag("5A").isConstructed)
        assertFailsWith<IllegalArgumentException> { TlvNode.primitive(Tag("70"), ByteArray(0)) }
    }
}
