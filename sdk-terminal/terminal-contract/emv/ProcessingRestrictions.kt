package com.acquirer.terminal.contract.emv

import java.time.LocalDate

enum class TransactionKind { PURCHASE, CASH }

/** Entradas das restrições de processamento (EMV 4.4 Book 3, §10.4). */
data class RestrictionInput(
    val iccApplicationVersion: Int?,
    val terminalApplicationVersion: Int,
    /** Application Usage Control (tag 9F07 / DF do cartão), 2 bytes, ou null. */
    val applicationUsageControl: ByteArray?,
    val issuerCountryCode: String?,
    val terminalCountryCode: String,
    val isAtm: Boolean,
    val kind: TransactionKind,
    val hasCashback: Boolean,
    val today: LocalDate,
    val effectiveDate: LocalDate?,
    val expirationDate: LocalDate?,
)

/**
 * Checagens de compatibilidade do cartão com o terminal. Não encerram a transação:
 * cada falha liga um bit na TVR e a decisão vem depois, na análise de ação (§10.4).
 */
object ProcessingRestrictions {

    fun apply(input: RestrictionInput, tvr: Tvr) {
        // §10.4.1: versão de aplicação
        val iccVersion = input.iccApplicationVersion
        if (iccVersion != null && iccVersion != input.terminalApplicationVersion) {
            tvr.set(TvrBit.ICC_TERMINAL_VERSION_DIFFERENT)
        }

        // §10.4.2: uso permitido (Application Usage Control)
        val usage = input.applicationUsageControl
        if (usage != null && usage.size != 2) {
            tvr.set(TvrBit.ICC_DATA_MISSING) // dado malformado do cartão: não derruba a transação
        } else if (usage != null) {
            if (!usageAllowsChannel(usage, input.isAtm)) tvr.set(TvrBit.SERVICE_NOT_ALLOWED)
            val issuer = input.issuerCountryCode
            if (issuer != null && !usageAllowsKind(usage, issuer, input)) {
                tvr.set(TvrBit.SERVICE_NOT_ALLOWED)
            }
        }

        // §10.4.3: vigência
        if (input.effectiveDate != null && input.today.isBefore(input.effectiveDate)) {
            tvr.set(TvrBit.APPLICATION_NOT_EFFECTIVE)
        }
        if (input.expirationDate != null && input.today.isAfter(input.expirationDate)) {
            tvr.set(TvrBit.EXPIRED_APPLICATION)
        }
    }

    /** Byte 1, b2 = ATMs; b1 = terminais que não são ATM (Table 42). */
    private fun usageAllowsChannel(usage: ByteArray, isAtm: Boolean): Boolean {
        val byte1 = usage[0].toInt() and 0xFF
        return if (isAtm) (byte1 and 0x02) != 0 else (byte1 and 0x01) != 0
    }

    /** Tabela 36: compara tipo de transação e cashback com domestic/international. */
    private fun usageAllowsKind(usage: ByteArray, issuerCountry: String, input: RestrictionInput): Boolean {
        val byte1 = usage[0].toInt() and 0xFF
        val byte2 = usage[1].toInt() and 0xFF
        val domestic = issuerCountry == input.terminalCountryCode
        val kindOk = when (input.kind) {
            TransactionKind.CASH -> if (domestic) (byte1 and 0x80) != 0 else (byte1 and 0x40) != 0
            TransactionKind.PURCHASE -> if (domestic) {
                (byte1 and 0x20) != 0 || (byte1 and 0x08) != 0 // domestic goods e/ou services
            } else {
                (byte1 and 0x10) != 0 || (byte1 and 0x04) != 0 // international goods e/ou services
            }
        }
        if (!kindOk) return false
        if (!input.hasCashback) return true
        return if (domestic) (byte2 and 0x80) != 0 else (byte2 and 0x40) != 0
    }
}
