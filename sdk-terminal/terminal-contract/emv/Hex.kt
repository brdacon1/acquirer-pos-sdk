package com.acquirer.terminal.contract.emv

import java.time.LocalDate

/** Conversões de binário usadas por todo o núcleo EMV. */
object Hex {
    private const val DIGITS = "0123456789ABCDEF"

    fun encode(bytes: ByteArray): String {
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            sb.append(DIGITS[v ushr 4]).append(DIGITS[v and 0x0F])
        }
        return sb.toString()
    }

    fun decode(hex: String): ByteArray {
        require(hex.length % 2 == 0) { "hex com tamanho ímpar" }
        return ByteArray(hex.length / 2) { i ->
            val hi = Character.digit(hex[i * 2], 16)
            val lo = Character.digit(hex[i * 2 + 1], 16)
            require(hi >= 0 && lo >= 0) { "caractere hex inválido" }
            ((hi shl 4) or lo).toByte()
        }
    }
}

/** BCD compactado, como nos campos numéricos EMV (n12 para valores, n4 para moeda). */
object Bcd {
    /** Codifica [value] em [byteLength] bytes BCD (ex.: 5000 -> 00 00 00 00 50 00 com 6 bytes). */
    fun encode(value: Long, byteLength: Int): ByteArray {
        require(value >= 0) { "BCD não aceita valor negativo" }
        val digits = value.toString().padStart(byteLength * 2, '0')
        require(digits.length == byteLength * 2) { "valor $value não cabe em $byteLength bytes BCD" }
        return Hex.decode(digits)
    }

    fun decode(bytes: ByteArray): Long {
        val digits = Hex.encode(bytes)
        require(digits.all { it.isDigit() }) { "BCD inválido" }
        return digits.toLong()
    }
}

/** Datas EMV em YYMMDD (ex.: expiração de CAPK e de aplicação). */
object EmvDate {
    fun parse(yymmdd: String): LocalDate {
        require(yymmdd.length == 6 && yymmdd.all { it.isDigit() }) { "data YYMMDD inválida: $yymmdd" }
        val year = 2000 + yymmdd.substring(0, 2).toInt()
        return LocalDate.of(year, yymmdd.substring(2, 4).toInt(), yymmdd.substring(4, 6).toInt())
    }

    fun format(date: LocalDate): String = "%02d%02d%02d".format(date.year % 100, date.monthValue, date.dayOfMonth)
}
