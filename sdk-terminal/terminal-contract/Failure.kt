package com.acquirer.terminal.contract

/** Falhas do núcleo. Mapeadas 1:1 para `SdkError` na fachada pública. */
sealed interface Failure {
    data object NotInitialized : Failure

    data object Busy : Failure

    data class TerminalBlocked(val reason: String) : Failure

    data object NoTables : Failure

    data object PendingSync : Failure

    data object CardNotSupported : Failure

    data object CardBlocked : Failure

    /** PIN errado até o limite de tentativas: o cartão fica bloqueado para senha. */
    data object PinBlocked : Failure

    data object CardRemoved : Failure

    data object Timeout : Failure

    data object HostUnavailable : Failure

    data class InvalidRequest(val field: String) : Failure

    /** Detalhe fica só no log, identificado por [diagnosticId]. */
    data class Internal(val diagnosticId: String) : Failure
}
