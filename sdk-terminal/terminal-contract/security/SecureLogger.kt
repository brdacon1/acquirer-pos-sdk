package com.acquirer.terminal.contract.security

/** Lista branca de campos que podem ir a log (doc §12.2). Qualquer outro campo é descartado. */
object LogFields {
    val allowed: Set<String> = setOf(
        "transactionId", "nsu", "hostNsu", "operation", "type", "amount", "entryMode",
        "aid", "brand", "maskedPan", "responseCode", "tvr", "tsi", "cvmResults", "cid",
        "state", "from", "to", "durationMs", "vendorCode", "sdkVersion", "tablesVersion",
        "configVersion", "reason", "count", "diagnosticId", "tag", "code",
    )
}

/** Luhn, usado para reconhecer PAN em texto. */
object Luhn {
    fun isValid(digits: String): Boolean {
        if (digits.isEmpty() || digits.any { !it.isDigit() }) return false
        var sum = 0
        var doubleIt = false
        for (c in digits.reversed()) {
            var d = c - '0'
            if (doubleIt) {
                d *= 2
                if (d > 9) d -= 9
            }
            sum += d
            doubleIt = !doubleIt
        }
        return sum % 10 == 0
    }
}

object PanDetector {
    /** True para texto com 13 a 19 dígitos (espaços e hífens ignorados) que passa no Luhn. */
    fun looksLikePan(value: Any?): Boolean {
        if (value !is String) return false
        val digits = value.filterNot { it == ' ' || it == '-' }
        return digits.length in 13..19 && digits.all { it.isDigit() } && Luhn.isValid(digits)
    }
}

/** Mascaramento: 6 primeiros + asteriscos + 4 últimos (doc §3.2). */
object PanMasker {
    fun mask(pan: String): String {
        val digits = pan.filter { it.isDigit() }
        require(digits.length in 13..19) { "PAN com tamanho inválido" }
        return digits.take(6) + "*".repeat(digits.length - 10) + digits.takeLast(4)
    }
}

/**
 * Logger seguro. Só grava campos da lista branca. Se um valor parecer PAN, o valor é
 * substituído por REDACTED; em modo [strict] (testes) lança exceção, para quebrar o build.
 */
class SecureLogger(
    private val sink: (LogRecord) -> Unit,
    private val nowMillis: () -> Long,
    private val strict: Boolean = false,
) {
    fun event(name: String, vararg fields: Pair<String, Any?>) {
        val safe = LinkedHashMap<String, String>()
        for ((key, value) in fields) {
            if (key !in LogFields.allowed) continue
            if (PanDetector.looksLikePan(value)) {
                check(!strict) { "PAN detectado no campo $key" }
                safe[key] = "REDACTED"
                continue
            }
            safe[key] = value?.toString() ?: "-"
        }
        sink(LogRecord(name, safe, nowMillis()))
    }
}

/** Registro de log já filtrado pela lista branca. Só chaves permitidas chegam aqui. */
data class LogRecord(val name: String, val fields: Map<String, String>, val atMillis: Long)
