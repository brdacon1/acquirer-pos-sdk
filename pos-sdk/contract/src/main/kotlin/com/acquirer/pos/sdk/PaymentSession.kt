package com.acquirer.pos.sdk

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Uma operação de pagamento em andamento. Eventos chegam por [events]; o resultado final por [await].
 * O app observa a sessão enquanto ela existir; após rotação de tela, use transactionStatus.
 */
public interface PaymentSession {
    /** Eventos para a UI, na ordem em que aconteceram. Um único coletor. */
    public val events: Flow<PaymentEvent>

    public suspend fun await(): PaymentResult

    /** Escolha de aplicação quando o cartão tem mais de uma. */
    public fun answer(selection: AppSelectionAnswer)

    /** Efetiva só antes do envio ao host. Depois disso, é ignorado (doc §3.2). */
    public fun cancel()
}
