# acquirer

Backend da adquirente. Toda chamada ao host passa pelo `AcquirerDatasource`, que é usado diretamente pelos usecases de transação e terminal (sem repositório de passagem).

**Depende de:** `terminal-contract` (vocabulário).

## Arquivos

| Arquivo | O que faz |
|---|---|
| `data/datasource/AcquirerDatasource.kt` | Datasource do backend: autorização, cancelamento, confirmação, reversão, status, fechamento de lote, configuração, tabelas e verificação de assinatura. |
| `data/datasource/FakeHost.kt` | Backend simulado com roteiro de respostas (`HostCall`), publicação de config e tabelas assinadas, e o `HmacSigner` (HMAC-SHA256, só para simulação). |
| `domain/entity/AcquirerModels.kt` | Modelos do host: `HostCall` (Ok, Rejected, NotSent, Unknown), `SignedPayload`, `AuthorizationRequest`/`Response`, `ReversalRequest` e `CancellationRequest`. |

Este arquivo é gerado a partir do código e deve ser atualizado junto com ele.
