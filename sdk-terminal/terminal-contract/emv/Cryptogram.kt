package com.acquirer.terminal.contract.emv

enum class CryptogramType { AAC, TC, ARQC, RFU }

/** Cryptogram Information Data (tag 9F27) decodificado. Table CCD 3, Annex C9/9.2.3. */
data class CryptogramInfo(
    val type: CryptogramType,
    /** b4: cartão pede advice (aviso posterior ao emissor). */
    val adviceRequired: Boolean,
    /** b3-b1: código de motivo ("no information given" = 0). */
    val reasonCode: Int,
)

object CryptogramInfoData {

    /**
     * Decodifica o byte CID. b8-b7 = tipo; b6-b5 = específico da bandeira (ignorado aqui);
     * b4 = advice; b3-b1 = motivo.
     */
    fun parse(cid: Int): CryptogramInfo {
        require(cid in 0..0xFF) { "CID deve ter 1 byte" }
        val type = when (cid and 0xC0) {
            0x00 -> CryptogramType.AAC
            0x40 -> CryptogramType.TC
            0x80 -> CryptogramType.ARQC
            else -> CryptogramType.RFU
        }
        return CryptogramInfo(
            type = type,
            adviceRequired = (cid and 0x08) != 0,
            reasonCode = cid and 0x07,
        )
    }

    fun encode(type: CryptogramType, adviceRequired: Boolean = false, reasonCode: Int = 0): Int {
        require(reasonCode in 0..7) { "motivo fora de 0..7" }
        val typeBits = when (type) {
            CryptogramType.AAC -> 0x00
            CryptogramType.TC -> 0x40
            CryptogramType.ARQC -> 0x80
            CryptogramType.RFU -> throw IllegalArgumentException("RFU não é um tipo válido para geração")
        }
        return typeBits or (if (adviceRequired) 0x08 else 0x00) or reasonCode
    }
}
