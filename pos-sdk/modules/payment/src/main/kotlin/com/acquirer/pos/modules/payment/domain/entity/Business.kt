package com.acquirer.pos.modules.payment.domain.entity

import com.acquirer.terminal.contract.DeviceCapability
import com.acquirer.terminal.contract.EntryMode

/** Constantes de negócio. A moeda é BRL (986); a versão multi-moeda virá com as tabelas. */
object Business {
    const val CURRENCY_BRL = "986"
    const val MAX_EXTERNAL_REFERENCE = 64

    /**
     * Modos aceitos para ler o cartão nesta venda.
     * - contato (CHIP): se o leitor tem contato;
     * - aproximação (CONTACTLESS): se o leitor tem aproximação, a configuração a habilitou
     *   (`contactlessMaxAmount` não nulo) e o valor cabe no limite.
     * Conjunto vazio: o terminal não consegue ler cartão para esta venda.
     */
    fun cardModes(capabilities: Set<DeviceCapability>, amount: Long, contactlessMaxAmount: Long?): Set<EntryMode> {
        val modes = mutableSetOf<EntryMode>()
        if (DeviceCapability.CONTACT in capabilities) modes += EntryMode.CHIP
        val contactlessAllowed = contactlessMaxAmount != null && amount <= contactlessMaxAmount
        if (DeviceCapability.CONTACTLESS in capabilities && contactlessAllowed) modes += EntryMode.CONTACTLESS
        return modes
    }
}
