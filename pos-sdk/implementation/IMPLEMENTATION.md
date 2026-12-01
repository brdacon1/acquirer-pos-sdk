# implementation

Implementação do contrato público: monta os módulos a partir das fontes de dados entregues pela distribuição e expõe `createAcquirerPos`. Quem usa é a distribuição (`mock-data`, e no futuro as do fabricante), não o app.

**Depende de:** `contract`, todos os módulos de `pos-sdk/modules` e os módulos de `sdk-terminal` (device, system).

## Arquivos

| Arquivo | O que faz |
|---|---|
| `src/main/kotlin/com/acquirer/pos/implementation/AcquirerPosDependencies.kt` | Fontes de dados que a distribuição entrega: device, printer, kernel, system (terminal) e acquirer, transactions, outbox, terminal (pagamento). |
| `src/main/kotlin/com/acquirer/pos/implementation/DefaultAcquirerPos.kt` | Implementação de `AcquirerPos`: delega cada operação ao usecase do módulo certo. Também define `createAcquirerPos(dependencies)`. |
| `src/main/kotlin/com/acquirer/pos/implementation/Mapping.kt` | Camada anticorrupção: converte os tipos internos (módulos e terminal) para os públicos (resultados, eventos, status, vocabulário) e de volta para as requisições. |
| `src/main/kotlin/com/acquirer/pos/implementation/OperationCommand.kt` | Exclusão mútua de operações: uma por vez, com o estado `running` que alimenta o `BUSY`. |
| `src/main/kotlin/com/acquirer/pos/implementation/PaymentSessionImpl.kt` | Implementação de `PaymentSession`: canal de eventos, escolha de aplicação e cancelamento antes do envio ao host. |
| `src/main/kotlin/com/acquirer/pos/implementation/PosModules.kt` | `PosModules` (conjunto de módulos montados, interno) e `assemble`, que cria os módulos na ordem de dependência. |
| `src/main/kotlin/com/acquirer/pos/implementation/PrinterAdapter.kt` | Expõe a impressora pelo contrato público. Qualquer falha vira UNAVAILABLE, nunca exceção. |

Este arquivo é gerado a partir do código e deve ser atualizado junto com ele.
