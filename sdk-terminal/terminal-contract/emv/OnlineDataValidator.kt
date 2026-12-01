package com.acquirer.terminal.contract.emv

/**
 * Problema encontrado no DE 55 antes de ir ao host. [code] e [tag] nunca carregam valor
 * de dado do cartão, para poderem ir ao log.
 */
data class DataIssue(val code: String, val tag: String? = null)

/**
 * Valida o TLV do chip antes da autorização online (doc §6.2, invariantes 4 e 5).
 *
 * - Campos obrigatórios presentes e com tamanho EMV;
 * - CID indica ARQC (o chip pediu autorização, não TC/AAC);
 * - Valor (9F02) e moeda (5F2A) iguais ao pedido: o valor do host é o mesmo do ARQC;
 * - Nenhum dado proibido (PAN, trilha) no pacote.
 */
object OnlineDataValidator {

    private val FIXED_SIZES: Map<Tag, Int> = mapOf(
        Tags.APPLICATION_CRYPTOGRAM to 8,
        Tags.ATC to 2,
        Tags.TVR to 5,
        Tags.AIP to 2,
        Tags.UNPREDICTABLE_NUMBER to 4,
        Tags.CRYPTOGRAM_INFORMATION_DATA to 1,
        Tags.TRANSACTION_DATE to 3,
        Tags.TRANSACTION_TYPE to 1,
    )

    fun validate(emvData: ByteArray, amount: Long, currencyCode: String): List<DataIssue> {
        val nodes = try {
            Tlv.decode(emvData)
        } catch (e: TlvException) {
            return listOf(DataIssue("TLV_MALFORMED"))
        }
        val issues = mutableListOf<DataIssue>()

        for (tag in Tags.REQUIRED_ONLINE_DATA) {
            if (Tlv.find(nodes, tag) == null) issues += DataIssue("MISSING", tag.hex)
        }
        for (tag in Tags.FORBIDDEN_IN_ONLINE_DATA) {
            if (Tlv.find(nodes, tag) != null) issues += DataIssue("FORBIDDEN", tag.hex)
        }
        for ((tag, size) in FIXED_SIZES) {
            val node = Tlv.find(nodes, tag) ?: continue
            if (node.value.size != size) issues += DataIssue("BAD_LENGTH", tag.hex)
        }

        val cid = Tlv.find(nodes, Tags.CRYPTOGRAM_INFORMATION_DATA)?.value?.firstOrNull()
        if (cid != null) {
            val info = CryptogramInfoData.parse(cid.toInt() and 0xFF)
            if (info.type != CryptogramType.ARQC) issues += DataIssue("NOT_ARQC", Tags.CRYPTOGRAM_INFORMATION_DATA.hex)
        }

        val amountNode = Tlv.find(nodes, Tags.AMOUNT_AUTHORISED)
        if (amountNode != null) {
            val encoded = runCatching { Bcd.decode(amountNode.value) }.getOrNull()
            if (encoded != amount) issues += DataIssue("AMOUNT_MISMATCH", Tags.AMOUNT_AUTHORISED.hex)
        }

        val currencyNode = Tlv.find(nodes, Tags.TRANSACTION_CURRENCY)
        if (currencyNode != null) {
            val expected = Bcd.encode(currencyCode.toLong(), 2)
            if (!currencyNode.value.contentEquals(expected)) issues += DataIssue("CURRENCY_MISMATCH", Tags.TRANSACTION_CURRENCY.hex)
        }

        return issues
    }
}
