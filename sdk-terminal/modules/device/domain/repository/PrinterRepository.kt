package com.acquirer.terminal.device.domain.repository

import com.acquirer.terminal.contract.Outcome
import com.acquirer.terminal.contract.device.PrinterState

/** Impressora do terminal, visto pelo SDK. Toda chamada devolve Outcome. */
interface PrinterRepository {
    suspend fun print(lines: List<String>): Outcome<PrinterState>
    suspend fun status(): Outcome<PrinterState>
}
