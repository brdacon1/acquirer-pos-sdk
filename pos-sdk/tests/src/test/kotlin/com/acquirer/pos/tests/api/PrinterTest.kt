package com.acquirer.pos.tests.api

import com.acquirer.pos.sdk.PrinterStatus
import com.acquirer.terminal.contract.device.PrinterState
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals

/** Impressora pelo contrato público: imprime, e falha vira status (nunca exceção). */
class PrinterTest {

    @Test
    fun `printing through the public contract reaches the printer`() = runBlocking {
        val f = SdkFixture()
        assertEquals(PrinterStatus.READY, f.sdk.printer.print(listOf("COMPROVANTE", "VALOR 50,00")))
        assertEquals(listOf("COMPROVANTE", "VALOR 50,00"), f.printerHardware.printed)
    }

    @Test
    fun `paper out is reported as status and nothing is printed`() = runBlocking {
        val f = SdkFixture()
        f.printerHardware.state = PrinterState.PAPER_OUT
        assertEquals(PrinterStatus.PAPER_OUT, f.sdk.printer.print(listOf("LINHA")))
        assertEquals(PrinterStatus.PAPER_OUT, f.sdk.printer.status())
        assertEquals(emptyList(), f.printerHardware.printed)
    }
}
