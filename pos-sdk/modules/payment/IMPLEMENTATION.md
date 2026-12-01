# payment

Pagamento inteiro, em três áreas: `payment` (venda, cancelamento e lote), `transaction` (registros, máquina de estados, outbox e recuperação) e `terminal` (configuração, tabelas, estado, inicialização e sincronismo). Não há mais repositórios de passagem: os usecases recebem os datasources diretamente.

**Depende de:** `acquirer` (backend) e os módulos do terminal (`device`, `terminal-contract`).

## Arquivos

| Arquivo | O que faz |
|---|---|
| `PaymentModule.kt` | Monta venda e lote: `SaleUseCase` e `CloseBatchUseCase`, a partir dos módulos de transação e terminal. |
| `domain/entity/PaymentModels.kt` | Resultados do pagamento: `PaymentOutcome`, `ReceiptData`, `DeclineReason`, `SaleRequest`, `VoidRequest`, `BatchOutcome`. |
| `domain/entity/PaymentHooks.kt` | Canais de interação com quem chama: emitir eventos, escolher aplicação e saber se houve cancelamento. São funções, não tela. |
| `domain/entity/Business.kt` | Constantes de negócio: moeda (986, BRL), tamanho máximo de referência e modos de leitura aceitos. |
| `domain/entity/CoreServices.kt` | Pacote de serviços que os usecases recebem: relógio, ids, logger seguro e versão do SDK (datasource do sistema). |
| `domain/usecase/SaleUseCase.kt` | Venda com cartão (§6.2): valida, grava `STARTED` antes de tudo, lê o cartão, gera ARQC, envia ao host com prazo, fecha no chip e confirma ou reverte. Também o cancelamento (§6.3). |
| `domain/usecase/RequestValidation.kt` | Validação da requisição: valor, tipo habilitado, parcelas e referência. Falha antes de tocar em hardware. |
| `domain/usecase/CloseBatchUseCase.kt` | Fechamento do lote (§11.3): vendas aprovadas do dia menos os cancelamentos confirmados. Recusa se houver envio pendente. |
| `transaction/TransactionModule.kt` | Monta transação: registros, outbox, `DrainOutboxUseCase`, `RecoverTransactionsUseCase` e `GetTransactionUseCase`. |
| `transaction/data/datasource/TransactionDatasource.kt` | Armazenamento de transações (salvar, buscar, próximo NSU, listar por estado). Produção: banco criptografado. |
| `transaction/data/datasource/OutboxDatasource.kt` | Armazenamento da outbox: enfileirar, listar pendentes, marcar, remover e mover para dead letter. |
| `transaction/data/datasource/InMemoryTransactionDatasource.kt` | Simulação em memória do armazenamento de transações. |
| `transaction/data/datasource/InMemoryOutboxDatasource.kt` | Simulação em memória da outbox, idempotente pela chave `REV:`/`CNF:`. |
| `transaction/domain/entity/TransactionEntities.kt` | Entidades: `TxState`, `Operation`, `TransactionRecord` (sem PAN completo), `OutboxKind` e `OutboxItem`. |
| `transaction/domain/entity/TxTransitions.kt` | Tabela de transições permitidas. Qualquer transição fora dela é erro. |
| `transaction/domain/usecase/DrainOutboxUseCase.kt` | Envia os pendentes ao host: reversões antes de confirmações, com backoff e dead letter. Devolve `DrainReport`. |
| `transaction/domain/usecase/RecoverTransactionsUseCase.kt` | Recuperação ao iniciar (§6.4): transações sem envio viram falha, enviadas viram reversão pendente, aprovadas viram confirmação pendente. |
| `transaction/domain/usecase/GetTransactionUseCase.kt` | Consulta o registro de uma transação. Só leitura. |
| `terminal/TerminalModule.kt` | Monta o terminal: repositório de estado, remoto, e os usecases de inicialização, sincronismo, desligamento e diagnóstico. |
| `terminal/data/datasource/TerminalDatasource.kt` | Armazenamento local de configuração e tabelas, como recebidas (corpo e assinatura). Guarda a última válida. |
| `terminal/data/datasource/InMemoryTerminalDatasource.kt` | Simulação em memória do armazenamento de configuração. |
| `terminal/data/model/TerminalConfigCodec.kt` | Codec TLV da configuração (tags privadas DFxx), com as regras de Annex B. |
| `terminal/data/model/EmvTablesCodec.kt` | Codec das tabelas EMV recebidas do backend (AIDs e CAPKs). |
| `terminal/data/model/KernelTablesMapper.kt` | Traduz as tabelas do terminal para o formato do kernel (`KernelAid`, `KernelCapk`) e as carrega no `CardRepository`. |
| `terminal/data/repository/TerminalRepositoryImpl.kt` | Único caminho de escrita da configuração e das tabelas: grava no storage e na memória no mesmo passo. Expõe o `snapshot`. |
| `terminal/data/repository/TerminalRemoteRepositoryImpl.kt` | Busca configuração e tabelas no backend e verifica assinatura e conteúdo. Não grava. |
| `terminal/domain/entity/TerminalConfig.kt` | Configuração remota: `MerchantInfo`, `Limits`, `Timeouts` e `TerminalConfig`, com versão e SDK mínimo. |
| `terminal/domain/entity/EmvTables.kt` | Tabelas EMV: `AidConfig`, `CapkConfig` (com checksum SHA-1) e `EmvTables`. |
| `terminal/domain/entity/TerminalState.kt` | Estado armazenado: `CoreState`, `InitResult`, `TerminalSnapshot`, `SyncReport`, `DiagnosticsSnapshot` e `Fetched`. |
| `terminal/domain/repository/TerminalRepository.kt` | Contrato do estado do terminal: `current`, `snapshot`, `commitConfig`, `commitTables`, `setStatus`, `recordInit`, `markSynced`. |
| `terminal/domain/repository/TerminalRemoteRepository.kt` | Contrato da busca no backend: configuração e tabelas, já verificadas. |
| `terminal/domain/usecase/InitializeTerminalUseCase.kt` | Inicialização (§4): integridade, dispositivo, recuperação, configuração, versão mínima do SDK e tabelas. Resultado é cacheado. |
| `terminal/domain/usecase/SyncTerminalUseCase.kt` | Sincronismo: envia a outbox e atualiza configuração e tabelas. |
| `terminal/domain/usecase/ShutdownTerminalUseCase.kt` | Desligamento: interrompe a espera do cartão e volta ao estado não inicializado. |
| `terminal/domain/usecase/GetDiagnosticsUseCase.kt` | Diagnóstico: versões, estado, pendências e último sincronismo. Só leitura. |
| `terminal/domain/usecase/TerminalReadiness.kt` | Regra de prontidão: o terminal pode operar agora? Função pura sobre o snapshot. |
| `terminal/domain/usecase/CapkPolicy.kt` | Tabelas utilizáveis nesta data (CAPK vencida ou com checksum ruim sai; quase vencida gera aviso). Derivado, nunca guardado. |
| `terminal/domain/usecase/VersionPolicy.kt` | `isVersionAtLeast`: compara versões do tipo `a.b.c` número a número. |

Este arquivo é gerado a partir do código e deve ser atualizado junto com ele.
