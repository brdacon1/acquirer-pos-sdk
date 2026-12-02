package com.acquirer.pos.tests.modules.payment

import com.acquirer.pos.modules.payment.domain.entity.Business
import com.acquirer.terminal.contract.DeviceCapability
import com.acquirer.terminal.contract.EntryMode
import kotlin.test.Test
import kotlin.test.assertEquals

/** Regra de modos de leitura: capacidade do leitor, configuração e limite por valor (doc §6.2). */
class CardModesTest {

    private val both = setOf(DeviceCapability.CONTACT, DeviceCapability.CONTACTLESS)

    @Test
    fun `contactless is offered only when the reader has it, the configuration enables it and the amount fits`() {
        assertEquals(setOf(EntryMode.CHIP, EntryMode.CONTACTLESS), Business.cardModes(both, 10_000, 10_000))
        assertEquals(setOf(EntryMode.CHIP), Business.cardModes(both, 10_001, 10_000))
        assertEquals(setOf(EntryMode.CHIP), Business.cardModes(both, 5_000, null))
        assertEquals(setOf(EntryMode.CHIP), Business.cardModes(setOf(DeviceCapability.CONTACT), 5_000, 10_000))
    }

    @Test
    fun `a reader without contact and without a usable contactless path reads no card`() {
        assertEquals(emptySet(), Business.cardModes(setOf(DeviceCapability.CONTACTLESS), 10_001, 10_000))
        assertEquals(emptySet(), Business.cardModes(setOf(DeviceCapability.MAGSTRIPE), 5_000, 10_000))
    }
}
