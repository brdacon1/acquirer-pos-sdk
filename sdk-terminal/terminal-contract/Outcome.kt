package com.acquirer.terminal.contract

import kotlinx.coroutines.CancellationException

/** Resultado de uma operação de dispositivo ou de kernel, sem exceções para fluxo normal. */
sealed interface Outcome<out T> {
    data class Ok<out T>(val value: T) : Outcome<T>

    data class Failed(val reason: FailureReason) : Outcome<Nothing>
}

sealed interface FailureReason {
    data object Timeout : FailureReason
    data object CardRemoved : FailureReason
    data object CardBlocked : FailureReason
    data object PinBlocked : FailureReason
    data object CardNotSupported : FailureReason
    data object ChipReadFailure : FailureReason
    data object Cancelled : FailureReason
    data class Vendor(val code: String) : FailureReason
}

/**
 * Equivalente ao `Result` do Flutter. O repositório envolve cada chamada ao datasource: exceção vira
 * [Outcome.Failed] com o nome da exceção como código. O cancelamento da coroutine é sempre repassado.
 */
suspend fun <T> guard(block: suspend () -> T): Outcome<T> = try {
    Outcome.Ok(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    Outcome.Failed(FailureReason.Vendor(e::class.simpleName ?: "UNKNOWN"))
}

/** [guard] para chamadas síncronas (ex.: leitura de informações do leitor). */
fun <T> guardSync(block: () -> T): Outcome<T> = try {
    Outcome.Ok(block())
} catch (e: Exception) {
    Outcome.Failed(FailureReason.Vendor(e::class.simpleName ?: "UNKNOWN"))
}

/** Achata um resultado que veio embrulhado duas vezes (guard sobre um datasource que já devolve Outcome). */
fun <T> Outcome<Outcome<T>>.flatten(): Outcome<T> = when (this) {
    is Outcome.Ok -> value
    is Outcome.Failed -> this
}
