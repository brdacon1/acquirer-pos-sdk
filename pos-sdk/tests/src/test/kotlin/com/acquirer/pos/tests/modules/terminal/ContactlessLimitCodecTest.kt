package com.acquirer.pos.tests.modules.terminal

import com.acquirer.pos.mockdata.FakeData
import com.acquirer.pos.modules.payment.terminal.data.model.TerminalConfigCodec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** O limite de aproximação é opcional na configuração assinada: presente, ele volta; ausente, continua ausente. */
class ContactlessLimitCodecTest {

    @Test
    fun `the contactless limit survives the codec`() {
        val config = FakeData.terminalConfig(contactlessMaxAmount = 10_000)
        assertEquals(10_000L, TerminalConfigCodec.decode(TerminalConfigCodec.encode(config)).limits.contactlessMaxAmount)
    }

    @Test
    fun `an absent contactless limit stays absent`() {
        val config = FakeData.terminalConfig()
        assertNull(TerminalConfigCodec.decode(TerminalConfigCodec.encode(config)).limits.contactlessMaxAmount)
    }
}
