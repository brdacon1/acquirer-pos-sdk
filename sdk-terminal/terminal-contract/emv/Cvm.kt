package com.acquirer.terminal.contract.emv

/** Métodos de verificação do portador (Annex C3, Table 43). Biometria e códigos de sistema ficam de fora. */
enum class CvmMethod(val code: Int) {
    FAIL_CVM_PROCESSING(0x00),
    PLAIN_PIN_ICC(0x01),
    ENCIPHERED_PIN_ONLINE(0x02),
    PLAIN_PIN_ICC_AND_SIGNATURE(0x03),
    ENCIPHERED_PIN_ICC(0x04),
    ENCIPHERED_PIN_ICC_AND_SIGNATURE(0x05),
    SIGNATURE(0x1E),
    NO_CVM_REQUIRED(0x1F);

    val isPin: Boolean
        get() = this in setOf(
            PLAIN_PIN_ICC,
            ENCIPHERED_PIN_ONLINE,
            PLAIN_PIN_ICC_AND_SIGNATURE,
            ENCIPHERED_PIN_ICC,
            ENCIPHERED_PIN_ICC_AND_SIGNATURE,
        )

    companion object {
        fun fromCode(code: Int): CvmMethod? = entries.firstOrNull { it.code == code }
    }
}

/** Condição de aplicação de uma regra (Annex C3, Table 44). */
enum class CvmCondition(val code: Int) {
    ALWAYS(0x00),
    UNATTENDED_CASH(0x01),
    NOT_UNATTENDED_NOT_MANUAL_NOT_CASHBACK(0x02),
    TERMINAL_SUPPORTS_CVM(0x03),
    MANUAL_CASH(0x04),
    PURCHASE_WITH_CASHBACK(0x05),
    APP_CURRENCY_UNDER_X(0x06),
    APP_CURRENCY_OVER_X(0x07),
    APP_CURRENCY_UNDER_Y(0x08),
    APP_CURRENCY_OVER_Y(0x09);

    companion object {
        fun fromCode(code: Int): CvmCondition? = entries.firstOrNull { it.code == code }
    }
}

/**
 * Regra CV (2 bytes). Byte 1: b7 = 0 → falha se o CVM não der certo; b7 = 1 → tenta a próxima regra.
 * Byte 1, b6-b1 = método. Byte 2 = condição.
 */
data class CvRule(val byte1: Int, val byte2: Int) {
    val methodCode: Int get() = byte1 and 0x3F
    val continuesOnFailure: Boolean get() = (byte1 and 0x40) != 0
}

class CvmFormatException(message: String) : IllegalArgumentException(message)

/** Lista CVM (tag 8E): X e Y (4 bytes cada, na moeda da aplicação) seguidos de regras CV. */
data class CvmList(val amountX: Long, val amountY: Long, val rules: List<CvRule>) {
    companion object {
        /**
         * Lista ausente ou sem regras é o mesmo caso (§10.5). Tamanho ímpar ou menor que 8
         * é erro de formato: o chamador encerra a transação (§7.5).
         */
        fun parse(bytes: ByteArray): CvmList {
            if (bytes.size < 8 || (bytes.size - 8) % 2 != 0) {
                throw CvmFormatException("CVM List com tamanho inválido: ${bytes.size}")
            }
            val x = unsignedInt(bytes, 0)
            val y = unsignedInt(bytes, 4)
            val rules = (8 until bytes.size step 2).map { CvRule(bytes[it].toInt() and 0xFF, bytes[it + 1].toInt() and 0xFF) }
            return CvmList(x, y, rules)
        }

        private fun unsignedInt(bytes: ByteArray, offset: Int): Long =
            (0 until 4).fold(0L) { acc, i -> (acc shl 8) or (bytes[offset + i].toLong() and 0xFF) }
    }
}

/** Resultado de uma tentativa de CVM feita pelo terminal (PIN pad, assinatura, etc.). */
enum class CvmAttempt { SUCCESS, FAILED, NOT_SUPPORTED }

/** Contexto para avaliar as condições das regras. Valores em centavos, moeda da aplicação. */
data class CvmContext(
    val amount: Long,
    val applicationCurrency: String?,
    val transactionCurrency: String,
    val isUnattendedCash: Boolean,
    val isManualCash: Boolean,
    val hasCashback: Boolean,
    val terminalSupports: (CvmMethod) -> Boolean,
)

/** Saída do processamento: CVM Results (9F34, 3 bytes), bits da TVR e marcador da TSI. */
data class CvmOutcome(
    val cvmResults: ByteArray,
    val tvrBits: List<TvrBit>,
    val cardholderVerificationPerformed: Boolean,
    val successful: Boolean,
)

/**
 * Processamento da lista CVM (EMV 4.4 Book 3, §10.5.5). Percorre as regras na ordem.
 * - Condição não atendida, ou método não reconhecido/suportado: segue para a próxima regra
 *   (quando b7 = 1) ou encerra como falha (b7 = 0).
 * - Método bem-sucedido: encerra com sucesso.
 * - "Fail CVM processing": encerra como falha, sem mais regras.
 */
object CvmProcessing {

    /** CVM Results para "No CVM performed" (Book 4, §6.3.4.5): 3F 00 00. */
    private val NO_CVM_PERFORMED = byteArrayOf(0x3F, 0x00, 0x00)

    fun run(
        list: CvmList?,
        context: CvmContext,
        attempt: (CvmMethod) -> CvmAttempt,
    ): CvmOutcome {
        if (list == null || list.rules.isEmpty()) {
            return CvmOutcome(NO_CVM_PERFORMED, emptyList(), cardholderVerificationPerformed = false, successful = false)
        }

        val bits = mutableListOf<TvrBit>()
        var lastRule: CvRule? = null

        for (rule in list.rules) {
            val method = CvmMethod.fromCode(rule.methodCode)
            if (!conditionMet(rule, list, context, method)) continue
            lastRule = rule

            if (method == CvmMethod.FAIL_CVM_PROCESSING) {
                bits += TvrBit.CARDHOLDER_VERIFICATION_NOT_SUCCESSFUL
                return finished(rule, success = false, bits)
            }
            if (method == CvmMethod.NO_CVM_REQUIRED) {
                return finished(rule, success = true, bits)
            }

            val result = when {
                method == null -> {
                    bits += TvrBit.UNRECOGNISED_CVM
                    null
                }
                !context.terminalSupports(method) -> CvmAttempt.NOT_SUPPORTED
                else -> attempt(method)
            }
            when (result) {
                CvmAttempt.SUCCESS -> return finished(rule, success = true, bits)
                CvmAttempt.NOT_SUPPORTED -> if (method?.isPin == true) bits += TvrBit.PIN_REQUIRED_PAD_NOT_PRESENT
                CvmAttempt.FAILED, null -> Unit
            }
            if (!rule.continuesOnFailure) {
                bits += TvrBit.CARDHOLDER_VERIFICATION_NOT_SUCCESSFUL
                return finished(rule, success = false, bits)
            }
        }

        // Lista esgotada sem sucesso.
        bits += TvrBit.CARDHOLDER_VERIFICATION_NOT_SUCCESSFUL
        val results = lastRule?.let { byteArrayOf(it.byte1.toByte(), it.byte2.toByte(), 0x01) }
            ?: byteArrayOf(0x3F, 0x00, 0x01)
        return CvmOutcome(results, bits, cardholderVerificationPerformed = true, successful = false)
    }

    private fun finished(rule: CvRule, success: Boolean, bits: List<TvrBit>): CvmOutcome {
        val status: Byte = (if (success) 0x02 else 0x01).toByte()
        return CvmOutcome(
            cvmResults = byteArrayOf(rule.byte1.toByte(), rule.byte2.toByte(), status),
            tvrBits = bits.toList(),
            cardholderVerificationPerformed = true,
            successful = success,
        )
    }

    private fun conditionMet(rule: CvRule, list: CvmList, ctx: CvmContext, method: CvmMethod?): Boolean {
        val condition = CvmCondition.fromCode(rule.byte2) ?: return false // RFU: a regra é ignorada
        val sameCurrency = ctx.applicationCurrency != null && ctx.applicationCurrency == ctx.transactionCurrency
        return when (condition) {
            CvmCondition.ALWAYS -> true
            CvmCondition.UNATTENDED_CASH -> ctx.isUnattendedCash
            CvmCondition.NOT_UNATTENDED_NOT_MANUAL_NOT_CASHBACK ->
                !ctx.isUnattendedCash && !ctx.isManualCash && !ctx.hasCashback
            CvmCondition.TERMINAL_SUPPORTS_CVM -> method != null && ctx.terminalSupports(method)
            CvmCondition.MANUAL_CASH -> ctx.isManualCash
            CvmCondition.PURCHASE_WITH_CASHBACK -> ctx.hasCashback
            CvmCondition.APP_CURRENCY_UNDER_X -> sameCurrency && ctx.amount < list.amountX
            CvmCondition.APP_CURRENCY_OVER_X -> sameCurrency && ctx.amount > list.amountX
            CvmCondition.APP_CURRENCY_UNDER_Y -> sameCurrency && ctx.amount < list.amountY
            CvmCondition.APP_CURRENCY_OVER_Y -> sameCurrency && ctx.amount > list.amountY
        }
    }
}
