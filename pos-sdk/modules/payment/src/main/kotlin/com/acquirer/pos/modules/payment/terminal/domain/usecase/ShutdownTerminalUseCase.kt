package com.acquirer.pos.modules.payment.terminal.domain.usecase

import com.acquirer.terminal.device.domain.repository.CardRepository
import com.acquirer.pos.modules.payment.terminal.domain.entity.CoreState
import com.acquirer.pos.modules.payment.terminal.domain.repository.TerminalRepository

/** Desliga o terminal: interrompe a espera de cartão e volta ao estado não inicializado. */
class ShutdownTerminalUseCase(
    private val terminal: TerminalRepository,
    private val cards: CardRepository,
) {
    suspend operator fun invoke() {
        cards.cancelWait()
        terminal.recordInit(null)
        terminal.setStatus(CoreState.NOT_INITIALIZED)
    }
}
