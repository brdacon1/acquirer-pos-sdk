package com.acquirer.pos.implementation

import com.acquirer.pos.sdk.Printer
import com.acquirer.pos.sdk.PrinterStatus
import com.acquirer.terminal.contract.Outcome
import com.acquirer.terminal.contract.device.PrinterState
import com.acquirer.terminal.device.domain.repository.PrinterRepository

/** Expõe a impressora do terminal pelo contrato público. Falha vira UNAVAILABLE, nunca exceção. */
internal class PrinterAdapter(private val repository: PrinterRepository) : Printer {
    override suspend fun print(lines: List<String>): PrinterStatus = repository.print(lines).toStatus()
    override suspend fun status(): PrinterStatus = repository.status().toStatus()
}

private fun Outcome<PrinterState>.toStatus(): PrinterStatus = when (this) {
    is Outcome.Ok -> when (value) {
        PrinterState.READY -> PrinterStatus.READY
        PrinterState.PAPER_OUT -> PrinterStatus.PAPER_OUT
        PrinterState.UNAVAILABLE -> PrinterStatus.UNAVAILABLE
    }
    is Outcome.Failed -> PrinterStatus.UNAVAILABLE
}
