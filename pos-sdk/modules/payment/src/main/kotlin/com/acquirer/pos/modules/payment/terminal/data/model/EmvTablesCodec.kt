package com.acquirer.pos.modules.payment.terminal.data.model

import com.acquirer.terminal.contract.emv.EmvDate
import com.acquirer.terminal.contract.emv.Tag
import com.acquirer.terminal.contract.emv.Tags
import com.acquirer.terminal.contract.emv.Tlv
import com.acquirer.terminal.contract.emv.TlvException
import com.acquirer.terminal.contract.emv.TlvNode
import com.acquirer.pos.modules.payment.terminal.domain.entity.AidConfig
import com.acquirer.pos.modules.payment.terminal.domain.entity.CapkConfig
import com.acquirer.pos.modules.payment.terminal.domain.entity.EmvTables

class InvalidPayloadException(message: String) : IllegalArgumentException(message)

/**
 * Codec das tabelas EMV recebidas do backend (corpo assinado).
 * Formato: '70' { DF01 versão, A1 {4F AID, DF02 marca, DF03 floor, DF04/05/06 TAC, ...}*, A2 {9F06 RID, 8F índice, DF07 validade YYMMDD, DF08 módulo, DF09 expoente, DF0A checksum}* }
 */
object EmvTablesCodec {
    private val ROOT = Tag("70")
    private val AID_ENTRY = Tag("A1")
    private val CAPK_ENTRY = Tag("A2")
    private val VERSION = Tag("DF01")
    private val AID = Tags.AID
    private val BRAND = Tag("DF02")
    private val FLOOR = Tag("DF03")
    private val TAC_DENIAL = Tag("DF04")
    private val TAC_ONLINE = Tag("DF05")
    private val TAC_DEFAULT = Tag("DF06")
    private val RID = Tag("9F06")
    private val INDEX = Tag("8F")
    private val EXPIRATION = Tag("DF07")
    private val MODULUS = Tag("DF08")
    private val EXPONENT = Tag("DF09")
    private val CHECKSUM = Tag("DF0A")

    fun encode(tables: EmvTables): ByteArray {
        val children = mutableListOf<TlvNode>(TlvNode.primitive(VERSION, intBytes(tables.version, 4)))
        for (aid in tables.aids) {
            children += TlvNode.template(
                AID_ENTRY,
                listOf(
                    TlvNode.primitive(AID, aid.aid),
                    TlvNode.primitive(BRAND, aid.brand.toByteArray(Charsets.US_ASCII)),
                    TlvNode.primitive(FLOOR, longBytes(aid.floorLimit)),
                    TlvNode.primitive(TAC_DENIAL, aid.tacDenial),
                    TlvNode.primitive(TAC_ONLINE, aid.tacOnline),
                    TlvNode.primitive(TAC_DEFAULT, aid.tacDefault),
                ),
            )
        }
        for (capk in tables.capks) {
            children += TlvNode.template(
                CAPK_ENTRY,
                listOf(
                    TlvNode.primitive(RID, capk.rid),
                    TlvNode.primitive(INDEX, byteArrayOf(capk.index.toByte())),
                    TlvNode.primitive(EXPIRATION, EmvDate.format(capk.expiration).toByteArray(Charsets.US_ASCII)),
                    TlvNode.primitive(MODULUS, capk.modulus),
                    TlvNode.primitive(EXPONENT, capk.exponent),
                    TlvNode.primitive(CHECKSUM, capk.checksum),
                ),
            )
        }
        return Tlv.encode(listOf(TlvNode.template(ROOT, children)))
    }

    fun decode(bytes: ByteArray): EmvTables {
        val root = parseRoot(bytes)
        val version = intFrom(requireOne(root.children, VERSION).value)
        val aids = root.childrenOf(AID_ENTRY).map { entry ->
            val aid = requireOne(entry.children, AID).value
            require(aid.size in 5..16) { "AID com tamanho inválido" }
            val tacs = listOf(TAC_DENIAL, TAC_ONLINE, TAC_DEFAULT).map { tag ->
                requireOne(entry.children, tag).value.also { require(it.size == 5) { "TAC deve ter 5 bytes" } }
            }
            AidConfig(
                aid = aid,
                brand = String(requireOne(entry.children, BRAND).value, Charsets.US_ASCII),
                floorLimit = longFrom(requireOne(entry.children, FLOOR).value),
                tacDenial = tacs[0],
                tacOnline = tacs[1],
                tacDefault = tacs[2],
            )
        }
        val capks = root.childrenOf(CAPK_ENTRY).map { entry ->
            val rid = requireOne(entry.children, RID).value
            require(rid.size == 5) { "RID deve ter 5 bytes" }
            val index = requireOne(entry.children, INDEX).value
            require(index.size == 1) { "índice de CAPK deve ter 1 byte" }
            val expiration = requireOne(entry.children, EXPIRATION).value
            val checksum = requireOne(entry.children, CHECKSUM).value
            require(checksum.size == 20) { "checksum de CAPK deve ter 20 bytes (SHA-1)" }
            CapkConfig(
                rid = rid,
                index = index[0].toInt() and 0xFF,
                modulus = requireOne(entry.children, MODULUS).value,
                exponent = requireOne(entry.children, EXPONENT).value,
                expiration = EmvDate.parse(String(expiration, Charsets.US_ASCII)),
                checksum = checksum,
            )
        }
        return EmvTables(version, aids, capks)
    }

    private fun parseRoot(bytes: ByteArray): TlvNode {
        val nodes = try {
            Tlv.decode(bytes)
        } catch (e: TlvException) {
            throw InvalidPayloadException("tabelas EMV com TLV inválido: ${e.message}")
        }
        return nodes.singleOrNull { it.tag == ROOT } ?: throw InvalidPayloadException("template raiz '70' ausente")
    }

    private fun requireOne(children: List<TlvNode>, tag: Tag): TlvNode =
        children.singleOrNull { it.tag == tag } ?: throw InvalidPayloadException("campo ${tag.hex} ausente ou repetido")

    internal fun intBytes(value: Int, size: Int): ByteArray =
        ByteArray(size) { i -> (value ushr (8 * (size - 1 - i))).toByte() }

    internal fun intFrom(bytes: ByteArray): Int = bytes.fold(0) { acc, b -> (acc shl 8) or (b.toInt() and 0xFF) }

    internal fun longBytes(value: Long): ByteArray = ByteArray(8) { i -> (value ushr (8 * (7 - i))).toByte() }

    internal fun longFrom(bytes: ByteArray): Long = bytes.fold(0L) { acc, b -> (acc shl 8) or (b.toLong() and 0xFF) }
}
