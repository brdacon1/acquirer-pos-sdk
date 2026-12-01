package com.acquirer.pos.modules.payment.domain.entity

import com.acquirer.terminal.contract.EntryMode

/** Constantes de negócio. A moeda é BRL (986); a versão multi-moeda virá com as tabelas. */
object Business {
    const val CURRENCY_BRL = "986"
    const val MAX_EXTERNAL_REFERENCE = 64

    /** Só contato nesta fase. Aproximação entra com limites por bandeira (roadmap fase 6). */
    val CARD_MODES: Set<EntryMode> = setOf(EntryMode.CHIP)
}
