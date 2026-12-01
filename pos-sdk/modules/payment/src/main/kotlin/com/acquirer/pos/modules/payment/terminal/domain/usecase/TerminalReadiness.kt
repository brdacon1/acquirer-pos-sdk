package com.acquirer.pos.modules.payment.terminal.domain.usecase

import com.acquirer.terminal.contract.Failure
import com.acquirer.pos.modules.payment.terminal.domain.entity.CoreState
import com.acquirer.pos.modules.payment.terminal.domain.entity.TerminalSnapshot

/** Regra de prontidão: o terminal pode operar agora? Função pura sobre o snapshot. */
object TerminalReadiness {
    fun failureFor(snapshot: TerminalSnapshot): Failure? = when (snapshot.status) {
        CoreState.NOT_INITIALIZED, CoreState.INITIALIZING -> Failure.NotInitialized
        CoreState.BLOCKED -> Failure.TerminalBlocked(snapshot.blockedReason ?: "BLOCKED")
        CoreState.READY -> null
    }
}
