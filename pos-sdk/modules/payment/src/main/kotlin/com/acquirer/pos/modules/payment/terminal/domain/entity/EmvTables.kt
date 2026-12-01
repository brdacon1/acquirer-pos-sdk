package com.acquirer.pos.modules.payment.terminal.domain.entity

import com.acquirer.terminal.contract.emv.ActionCode
import com.acquirer.terminal.contract.emv.ActionCodeSet
import java.security.MessageDigest
import java.time.LocalDate

/** AID habilitado com seus códigos de ação da adquirente (TAC) e floor limit. */
data class AidConfig(
    val aid: ByteArray,
    val brand: String,
    val floorLimit: Long,
    val tacDenial: ByteArray,
    val tacOnline: ByteArray,
    val tacDefault: ByteArray,
) {
    fun terminalActionCodes(): ActionCodeSet = ActionCodeSet(
        ActionCode.of(tacDenial),
        ActionCode.of(tacOnline),
        ActionCode.of(tacDefault),
    )
}

/** Chave pública da bandeira (CAPK) para autenticação offline. */
data class CapkConfig(
    val rid: ByteArray,
    val index: Int,
    val modulus: ByteArray,
    val exponent: ByteArray,
    val expiration: LocalDate,
    val checksum: ByteArray,
) {
    /** SHA-1 sobre RID, índice, módulo e expoente (EMV Book 3, Table "CA Public Key Check Sum"). */
    fun checksumMatches(): Boolean {
        val digest = MessageDigest.getInstance("SHA-1")
        digest.update(rid)
        digest.update(index.toByte())
        digest.update(modulus)
        digest.update(exponent)
        return digest.digest().contentEquals(checksum)
    }
}

data class EmvTables(val version: Int, val aids: List<AidConfig>, val capks: List<CapkConfig>)
