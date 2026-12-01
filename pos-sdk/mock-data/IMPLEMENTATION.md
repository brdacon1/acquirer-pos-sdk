# mock-data

Distribuição com dados fixos (hardcoded) para simular transações sem terminal nem backend. O app em desenvolvimento usa `AcquirerPos.create()`.

**Depende de:** `contract`, `implementation`, os módulos de pagamento, `device`, `system` e `hardware-simulator`.

## Arquivos

| Arquivo | O que faz |
|---|---|
| `src/main/kotlin/com/acquirer/pos/mockdata/FakeData.kt` | Dados de exemplo: configuração do terminal, tabelas EMV com AID e CAPK de checksum válido, e o terminal de referência para os testes. |
| `src/main/kotlin/com/acquirer/pos/mockdata/SimulatedTerminal.kt` | Monta o SDK inteiro com os fakes (`FakeDevice`, `FakeKernel`, `FakeHost`, `InMemory*`) e publica a configuração do backend simulado. Define `AcquirerPos.create()`. |

Este arquivo é gerado a partir do código e deve ser atualizado junto com ele.
