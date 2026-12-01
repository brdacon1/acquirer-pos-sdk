package com.acquirer.pos.sdk

/** Estado da impressora do terminal. */
public enum class PrinterStatus { READY, PAPER_OUT, UNAVAILABLE }

/**
 * Impressora do terminal. Nunca lança: falha vira o status devolvido.
 * Imprime comprovantes e textos simples, uma linha por item da lista.
 */
public interface Printer {
    /** Imprime as linhas e devolve o estado depois da impressão (READY quando impressa). */
    public suspend fun print(lines: List<String>): PrinterStatus
    public suspend fun status(): PrinterStatus
}
