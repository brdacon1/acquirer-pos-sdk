package com.acquirer.terminal.contract.emv

import java.io.ByteArrayOutputStream

/** Tag BER-TLV (1 a 3 bytes) em hexadecimal maiúsculo, ex.: "9F26". */
@JvmInline
value class Tag(val hex: String) {
    init {
        require(hex.length in 2..6 && hex.length % 2 == 0 && hex.all { it in "0123456789ABCDEF" }) {
            "tag inválida: $hex"
        }
    }

    /** Bit 6 do primeiro byte: 1 = construído (contém outros TLVs), 0 = primitivo (Annex B, B1). */
    val isConstructed: Boolean
        get() = (Hex.decode(hex)[0].toInt() and 0x20) != 0

    override fun toString(): String = hex
}

/** Objeto TLV decodificado. Primitivo: [value]. Construído: [children] (e [value] é o trecho bruto). */
class TlvNode private constructor(
    val tag: Tag,
    val value: ByteArray,
    val children: List<TlvNode>,
) {
    fun childrenOf(tag: Tag): List<TlvNode> = children.filter { it.tag == tag }

    companion object {
        fun primitive(tag: Tag, value: ByteArray): TlvNode {
            require(!tag.isConstructed) { "tag ${tag.hex} é construída" }
            return TlvNode(tag, value.copyOf(), emptyList())
        }

        fun template(tag: Tag, children: List<TlvNode>): TlvNode {
            require(tag.isConstructed) { "tag ${tag.hex} não é construída" }
            return TlvNode(tag, ByteArray(0), children.toList())
        }

        internal fun decoded(tag: Tag, value: ByteArray, children: List<TlvNode>) = TlvNode(tag, value, children)
    }
}

class TlvException(message: String) : IllegalArgumentException(message)

/**
 * Codec BER-TLV conforme EMV 4.4 Book 3, Annex B:
 * - B1: tag de 1 ou 2+ bytes (5 bits baixos = 11111 indica continuação);
 * - B2: length de 1 byte (0-127) ou forma longa 0x81/0x82/0x83;
 * - B3: valor primitivo ou template construído.
 *
 * Decodificação estrita: rejeita truncamento, length indefinido (0x80), forma longa
 * não mínima e profundidade excessiva. Bytes 0x00 entre objetos são ignorados (B1).
 */
object Tlv {
    const val MAX_DEPTH = 8

    fun decode(bytes: ByteArray): List<TlvNode> = decodeRange(bytes, 0, bytes.size, 0)

    fun encode(nodes: List<TlvNode>): ByteArray {
        val out = ByteArrayOutputStream()
        for (node in nodes) {
            val tagBytes = Hex.decode(node.tag.hex)
            val payload = if (node.tag.isConstructed) encode(node.children) else node.value
            out.write(tagBytes)
            out.write(encodeLength(payload.size))
            out.write(payload)
        }
        return out.toByteArray()
    }

    /** Busca recursiva pela primeira ocorrência de [tag]. */
    fun find(nodes: List<TlvNode>, tag: Tag): TlvNode? {
        for (node in nodes) {
            if (node.tag == tag) return node
            if (node.children.isNotEmpty()) {
                find(node.children, tag)?.let { return it }
            }
        }
        return null
    }

    internal fun encodeLength(length: Int): ByteArray = when {
        length < 0 -> throw TlvException("length negativo")
        length < 0x80 -> byteArrayOf(length.toByte())
        length <= 0xFF -> byteArrayOf(0x81.toByte(), length.toByte())
        length <= 0xFFFF -> byteArrayOf(0x82.toByte(), (length ushr 8).toByte(), length.toByte())
        length <= 0xFFFFFF -> byteArrayOf(0x83.toByte(), (length ushr 16).toByte(), (length ushr 8).toByte(), length.toByte())
        else -> throw TlvException("length acima de 3 bytes")
    }

    private fun decodeRange(bytes: ByteArray, start: Int, end: Int, depth: Int): List<TlvNode> {
        if (depth > MAX_DEPTH) throw TlvException("profundidade TLV acima de $MAX_DEPTH")
        val out = mutableListOf<TlvNode>()
        var pos = start
        while (pos < end) {
            if (bytes[pos] == 0x00.toByte()) {
                pos++
                continue
            }
            val tagStart = pos
            val first = bytes[pos].toInt() and 0xFF
            pos++
            if ((first and 0x1F) == 0x1F) {
                do {
                    if (pos >= end) throw TlvException("tag truncada")
                    val next = bytes[pos].toInt() and 0xFF
                    pos++
                } while ((next and 0x80) != 0)
            }
            val tag = Tag(Hex.encode(bytes.copyOfRange(tagStart, pos)))

            if (pos >= end) throw TlvException("length ausente para ${tag.hex}")
            val lengthByte = bytes[pos].toInt() and 0xFF
            pos++
            val length = when {
                lengthByte < 0x80 -> lengthByte
                lengthByte == 0x80 -> throw TlvException("length indefinido não é permitido (${tag.hex})")
                else -> {
                    val count = lengthByte and 0x7F
                    if (count > 3) throw TlvException("length com mais de 3 bytes (${tag.hex})")
                    if (pos + count > end) throw TlvException("length truncado (${tag.hex})")
                    var value = 0
                    repeat(count) {
                        value = (value shl 8) or (bytes[pos].toInt() and 0xFF)
                        pos++
                    }
                    if (value < 0x80) {
                        throw TlvException("forma longa não mínima (${tag.hex})")
                    }
                    value
                }
            }
            if (pos + length > end) throw TlvException("valor truncado para ${tag.hex}")

            val value = bytes.copyOfRange(pos, pos + length)
            val children = if (tag.isConstructed) decodeRange(bytes, pos, pos + length, depth + 1) else emptyList()
            out += TlvNode.decoded(tag, value, children)
            pos += length
        }
        return out
    }
}
