package com.acquirer.pos.modules.payment.terminal.data.model

import com.acquirer.terminal.contract.emv.Tag
import com.acquirer.terminal.contract.emv.Tlv
import com.acquirer.terminal.contract.emv.TlvException
import com.acquirer.terminal.contract.emv.TlvNode
import com.acquirer.pos.modules.payment.terminal.domain.entity.Limits
import com.acquirer.pos.modules.payment.terminal.domain.entity.MerchantInfo
import com.acquirer.pos.modules.payment.terminal.domain.entity.TerminalConfig
import com.acquirer.pos.modules.payment.terminal.domain.entity.Timeouts
import com.acquirer.terminal.contract.PaymentType

class InvalidConfigException(message: String) : IllegalArgumentException(message)

/** Codec TLV da configuração. Mesmas regras de Annex B, com tags privadas (DFxx). */
object TerminalConfigCodec {
    private val ROOT = Tag("70")
    private val VERSION = Tag("DF10")
    private val MERCHANT_NAME = Tag("DF11")
    private val MERCHANT_TAX_ID = Tag("DF12")
    private val MERCHANT_MCC = Tag("DF13")
    private val ENABLED_TYPES = Tag("DF14")
    private val MAX_AMOUNT = Tag("DF15")
    private val MAX_INSTALLMENTS = Tag("DF16")
    private val CARD_TIMEOUT = Tag("DF17")
    private val PIN_TIMEOUT = Tag("DF18")
    private val HOST_TIMEOUT = Tag("DF19")
    private val FLAGS = Tag("DF1A")
    private val PENDING_MAX_AGE = Tag("DF1B")
    private val MIN_SDK_VERSION = Tag("DF1C")
    private val TERMINAL_COUNTRY = Tag("DF1D")
    private val EMV_APP_VERSION = Tag("DF1E")
    /** Opcional: ausente quando a aproximação está desligada. */
    private val CONTACTLESS_MAX = Tag("DF1F")

    private val TYPE_BITS = mapOf(PaymentType.CREDIT to 0x01, PaymentType.DEBIT to 0x02, PaymentType.VOUCHER to 0x04)

    fun encode(config: TerminalConfig): ByteArray {
        val typesMask = config.enabledTypes.fold(0) { acc, type -> acc or (TYPE_BITS.getValue(type)) }
        val flags = (if (config.forceOnline) 0x01 else 0) or (if (config.offlineApprovalAllowed) 0x02 else 0)
        val children = listOf(
            prim(VERSION, EmvTablesCodec.intBytes(config.version, 4)),
            prim(MERCHANT_NAME, ascii(config.merchant.name)),
            prim(MERCHANT_TAX_ID, ascii(config.merchant.taxId)),
            prim(MERCHANT_MCC, ascii(config.merchant.mcc)),
            prim(ENABLED_TYPES, byteArrayOf(typesMask.toByte())),
            prim(MAX_AMOUNT, EmvTablesCodec.longBytes(config.limits.maxAmount)),
            prim(MAX_INSTALLMENTS, byteArrayOf(config.limits.maxInstallments.toByte())),
            prim(CARD_TIMEOUT, EmvTablesCodec.intBytes(config.timeouts.cardMillis.toInt(), 4)),
            prim(PIN_TIMEOUT, EmvTablesCodec.intBytes(config.timeouts.pinMillis.toInt(), 4)),
            prim(HOST_TIMEOUT, EmvTablesCodec.intBytes(config.timeouts.hostMillis.toInt(), 4)),
            prim(FLAGS, byteArrayOf(flags.toByte())),
            prim(PENDING_MAX_AGE, EmvTablesCodec.longBytes(config.pendingReversalMaxAgeMillis)),
            prim(MIN_SDK_VERSION, ascii(config.minSdkVersion)),
            prim(TERMINAL_COUNTRY, ascii(config.terminalCountryCode)),
            prim(EMV_APP_VERSION, EmvTablesCodec.intBytes(config.emvApplicationVersion, 2)),
        ) + listOfNotNull(config.limits.contactlessMaxAmount?.let { prim(CONTACTLESS_MAX, EmvTablesCodec.longBytes(it)) })
        return Tlv.encode(listOf(TlvNode.template(ROOT, children)))
    }

    fun decode(bytes: ByteArray): TerminalConfig {
        val nodes = try {
            Tlv.decode(bytes)
        } catch (e: TlvException) {
            throw InvalidPayloadException("configuração com TLV inválido: ${e.message}")
        }
        val root = nodes.singleOrNull { it.tag == ROOT }
            ?: throw InvalidPayloadException("template raiz '70' ausente na configuração")

        fun field(tag: Tag): ByteArray = root.children.singleOrNull { it.tag == tag }?.value
            ?: throw InvalidPayloadException("campo ${tag.hex} ausente na configuração")

        val typesMask = field(ENABLED_TYPES)[0].toInt()
        val enabled = TYPE_BITS.filterValues { (typesMask and it) != 0 }.keys
        if (enabled.isEmpty()) throw InvalidConfigException("nenhum tipo de pagamento habilitado")
        val flags = field(FLAGS)[0].toInt()

        return TerminalConfig(
            version = EmvTablesCodec.intFrom(field(VERSION)),
            merchant = MerchantInfo(
                name = String(field(MERCHANT_NAME), Charsets.US_ASCII),
                taxId = String(field(MERCHANT_TAX_ID), Charsets.US_ASCII),
                mcc = String(field(MERCHANT_MCC), Charsets.US_ASCII),
            ),
            enabledTypes = enabled,
            limits = Limits(
                maxAmount = EmvTablesCodec.longFrom(field(MAX_AMOUNT)),
                maxInstallments = field(MAX_INSTALLMENTS)[0].toInt() and 0xFF,
                contactlessMaxAmount = root.children.singleOrNull { it.tag == CONTACTLESS_MAX }?.value?.let { EmvTablesCodec.longFrom(it) },
            ),
            timeouts = Timeouts(
                cardMillis = EmvTablesCodec.intFrom(field(CARD_TIMEOUT)).toLong(),
                pinMillis = EmvTablesCodec.intFrom(field(PIN_TIMEOUT)).toLong(),
                hostMillis = EmvTablesCodec.intFrom(field(HOST_TIMEOUT)).toLong(),
            ),
            forceOnline = (flags and 0x01) != 0,
            offlineApprovalAllowed = (flags and 0x02) != 0,
            pendingReversalMaxAgeMillis = EmvTablesCodec.longFrom(field(PENDING_MAX_AGE)),
            minSdkVersion = String(field(MIN_SDK_VERSION), Charsets.US_ASCII),
            terminalCountryCode = String(field(TERMINAL_COUNTRY), Charsets.US_ASCII),
            emvApplicationVersion = EmvTablesCodec.intFrom(field(EMV_APP_VERSION)),
        )
    }

    private fun prim(tag: Tag, value: ByteArray): TlvNode = TlvNode.primitive(tag, value)

    private fun ascii(text: String): ByteArray = text.toByteArray(Charsets.US_ASCII)
}
