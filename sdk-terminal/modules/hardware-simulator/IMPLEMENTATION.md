# hardware-simulator

Máquina simulada do terminal: implementa os datasources do `terminal-contract` com comportamento controlável por teste. Não vai para o app de produção.

**Depende de:** `device` e `system`.

## Arquivos

| Arquivo | O que faz |
|---|---|
| `src/main/kotlin/com/acquirer/terminal/simulator/FakeDevice.kt` | Leitor simulado: roteiro de cartões, espera que aceita cancelamento, estado de integridade e impressão simulada. |
| `src/main/kotlin/com/acquirer/terminal/simulator/FakeKernel.kt` | Kernel simulado: `ChipProfile` descreve o cartão (AIDs, TVR, recusa após aprovação do host). Decide com as regras EMV do `shared` (TAA, TRM). |
| `src/main/kotlin/com/acquirer/terminal/simulator/FakePrinter.kt` | Impressora simulada: guarda as linhas impressas e aceita trocar o estado (papel acabado, indisponível). |
| `src/main/kotlin/com/acquirer/terminal/simulator/FakeSystemDatasource.kt` | Sistema simulado: relógio controlável, ids sequenciais, aleatoriedade determinística e log em memória. |

Este arquivo é gerado a partir do código e deve ser atualizado junto com ele.
