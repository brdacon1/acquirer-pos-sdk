package com.acquirer.terminal.contract.device

sealed interface IntegrityVerdict {
    data object Trusted : IntegrityVerdict
    /** Root, depurador, hook, assinatura do APK ou tamper do fabricante. Vira BLOCKED. */
    data class Compromised(val reason: String) : IntegrityVerdict
}
