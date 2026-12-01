package com.acquirer.terminal.contract.device

/** Estado físico da impressora. */
enum class PrinterState { READY, PAPER_OUT, UNAVAILABLE }

/** Impressora do terminal, como o fabricante a expõe. Produção: SDK do fabricante. Simulação: FakePrinter. */
interface PrinterDatasource {
    /** Imprime as linhas e devolve o estado depois da impressão. */
    suspend fun print(lines: List<String>): PrinterState
    suspend fun status(): PrinterState
}
