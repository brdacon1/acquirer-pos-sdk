
package com.acquirer.pos.sdk

import kotlinx.coroutines.flow.StateFlow

/**
 * Contrato público do SDK de pagamento: o único tipo que o app chama.
 *
 * Quem cria a instância é a distribuição (ex.: `pos-sdk:mock-data`, com `AcquirerPos.create()`).
 * O app nunca vê o terminal nem os módulos internos.
 */
public interface AcquirerPos {
    public val state: StateFlow<SdkState>
    /** Impressora do terminal. */
    public val printer: Printer
    /** Inicia o SDK (idempotente: chamadas concorrentes esperam a primeira). */
    public suspend fun initialize(): InitResult
    /** Pagamento completo: lê o cartão, autoriza com o host e fecha no chip. Eventos por [PaymentSession.events]. */
    public fun startPayment(request: PaymentRequest): PaymentSession
    /** Cancelamento de uma venda confirmada. */
    public fun startCancellation(request: CancellationRequest): PaymentSession
    public suspend fun transactionStatus(id: TransactionId): TransactionInfo?
    public suspend fun closeBatch(): BatchResult
    public suspend fun syncNow(): SyncResult
    public suspend fun diagnostics(): Diagnostics
    public suspend fun shutdown()

    public companion object
}
