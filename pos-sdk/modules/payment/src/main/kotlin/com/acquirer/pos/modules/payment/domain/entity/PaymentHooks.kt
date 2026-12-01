package com.acquirer.pos.modules.payment.domain.entity

import com.acquirer.terminal.contract.kernel.CardApplication
import com.acquirer.terminal.contract.kernel.TerminalEvent

/**
 * Canais de interação de uma operação de pagamento com quem a chama. São funções, não um tipo de UI:
 * o usecase de venda não conhece tela nem presenter.
 */
class PaymentHooks(
    val emit: (TerminalEvent) -> Unit,
    val chooseApplication: suspend (List<CardApplication>) -> Int?,
    val isCancelRequested: () -> Boolean,
)
