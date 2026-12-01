package com.acquirer.terminal.simulator

import com.acquirer.terminal.contract.device.PrinterDatasource
import com.acquirer.terminal.contract.device.PrinterState

/** Impressora simulada: guarda o que foi impresso e aceita trocar o estado (papel acabou, desligada). */
class FakePrinter : PrinterDatasource {
    /** Todas as linhas impressas, na ordem. */
    val printed = mutableListOf<String>()
    var state: PrinterState = PrinterState.READY

    override suspend fun print(lines: List<String>): PrinterState {
        if (state != PrinterState.READY) return state
        printed += lines
        return PrinterState.READY
    }

    override suspend fun status(): PrinterState = state
}
