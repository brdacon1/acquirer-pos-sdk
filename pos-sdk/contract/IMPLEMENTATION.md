# contract

O contrato público do SDK de pagamento: o que o app importa. Não depende de nenhum módulo interno nem do terminal.

**Depende de:** Só coroutines.

## Arquivos

| Arquivo | O que faz |
|---|---|
| `src/main/kotlin/com/acquirer/pos/sdk/AcquirerPos.kt` | Interface da fachada: `initialize`, `printer`, `startPayment`, `startCancellation`, `transactionStatus`, `closeBatch`, `syncNow`, `diagnostics` e `shutdown`. A implementação fica em `implementation`. |
| `src/main/kotlin/com/acquirer/pos/sdk/Models.kt` | Modelos públicos: `SdkInfo` (versão), `SdkState`, `SdkError`, `InitResult`, `PaymentRequest`, `CancellationRequest`, `PaymentEvent`, `PaymentResult`, `ReceiptData`, `TransactionInfo`, `BatchResult`, `SyncResult` e `Diagnostics`. |
| `src/main/kotlin/com/acquirer/pos/sdk/PaymentSession.kt` | Interface de uma operação de pagamento: `events` (eventos para a tela), `await()` (resultado final), `answer()` (escolha de aplicação) e `cancel()`. |
| `src/main/kotlin/com/acquirer/pos/sdk/Printer.kt` | Contrato da impressora: `print(lines)` e `status()`, com o enum `PrinterStatus` (READY, PAPER_OUT, UNAVAILABLE). |
| `src/main/kotlin/com/acquirer/pos/sdk/Vocabulary.kt` | Vocabulário público: `TransactionId`, `PaymentType`, `EntryMode`, `CardApplication` e `MessageCode`. Separado do vocabulário do terminal de propósito. |

Este arquivo é gerado a partir do código e deve ser atualizado junto com ele.
