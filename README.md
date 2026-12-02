# Acquirer POS SDK (Kotlin)

SDK de pagamento presencial para terminais Android POS, seguindo:

- `pos-payment-sdk.md`: arquitetura de referência (módulos, API pública, máquina de estados, outbox, segurança, testes);
- `EMV_v4.4_Book_3_Application_Specification.pdf`: regras de TLV (Annex B), TVR/TSI (Annex C), análise de ação do terminal (§10.7), gerenciamento de risco (§10.6), restrições de processamento (§10.4), verificação do portador (§10.5) e CID (Table CCD 3);
- o diagrama "Venda com cartão no POS, step a step" (steps 1 a 11).

Este projeto cobre a **fase 1 e o núcleo da fase 2** do roadmap: contratos, núcleo, recovery, outbox, fakes e fachada pública. Os adapters Android (Sunmi, Ingenico, Room, host HTTP) ficam para as fases 2 a 5 (ver [Pendências](#pendências)).

## Estrutura e quem consome cada módulo

Cada módulo Gradle é uma pasta com `data/` e `domain/`, no mesmo formato dos módulos do app Flutter. A regra completa está em [ARCHITECTURE.md](ARCHITECTURE.md).

```
acquirer-pos-sdk/
├── sdk-terminal/                     CAMADA DO FABRICANTE. Nunca exposta: só o pos-sdk a usa.
│   ├── terminal-contract/            Vocabulário, Outcome/guard, EMV e os datasources (device, printer, kernel, system)
│   └── modules/
│       ├── device/                   Leitor, impressora e kernel EMV (repositórios e binds)
│       ├── hardware-simulator/       Máquina simulada: fakes dos datasources
│       ├── ingenico/                 Datasource que fala com o SDK da Ingenico (a implementar)
│       └── sunmi/                    Datasource que fala com o SDK da Sunmi (a implementar)
└── pos-sdk/                          O SDK que o app consome
    ├── contract/                     O QUE O APP IMPORTA: AcquirerPos, PaymentSession, Printer, modelos
    ├── implementation/               Montagem e implementação: createAcquirerPos(dependencies)
    ├── modules/
    │   ├── acquirer/                 Backend da adquirente (datasource e fake)
    │   └── payment/                  Pagamento: venda, lote e as áreas transaction (registros, outbox) e terminal (configuração, estado)
    ├── mock-data/                    Fixtures e montagem do terminal simulado (uso interno dos testes e da simulação)
    ├── simulation/                   O QUE O APP DE SIMULAÇÃO IMPORTA: SimulatedPos e SimulationProfile (só tipos públicos)
    ├── simulator-cli/                App de simulação independente, sem Android: roda o SDK sozinho pela fachada
    └── tests/                        Suíte
```

| Módulo | Quem usa | O que é |
|---|---|---|
| `pos-sdk/implementation` | **App** | API pública: `AcquirerPos`, `PaymentSession`, eventos, resultados |
| `pos-sdk/mock-data` | App (dev e testes) | Terminal simulado completo, sem hardware nem rede |
| `shared`, `modules/*` | Só o SDK | Implementação. O app não importa nada daqui |
| `modules/acquirer`, `device`, `kernel`, `system` | Integrador | Cada um recebe uma fonte de dados real (HTTP, SDK do fabricante, relógio) |

Cada sistema externo é um módulo com seu datasource, dentro do próprio módulo. Cada fake fica dentro do módulo que simula: os do terminal em `sdk-terminal/modules/hardware-simulator` (`FakeDevice`, `FakeKernel`, `FakeSystemDatasource`, `FakePrinter`), e os do pagamento no próprio módulo (`FakeHost` em `acquirer`, `InMemory*` em `transaction` e `terminal`). `pos-sdk/mock-data` só monta o conjunto e fornece os dados de exemplo. Trocar o fake pela implementação real é trocar a fonte entregue à `createAcquirerPos`.

O backend é chamado **pelo SDK**, nunca pelo app. O app só inicia uma operação, recebe eventos e o resultado final, e responde à escolha de aplicação.

### Como o app integra

O app importa só `pos-sdk:contract` e a distribuição escolhida. Hoje, para desenvolver, a distribuição é `pos-sdk:simulation`, que expõe `SimulatedPos` com tipos públicos e esconde o núcleo (`mock-data`, `hardware-simulator`, `payment`) em `implementation`:

```kotlin
import com.acquirer.pos.sdk.AcquirerPos
import com.acquirer.pos.sdk.PaymentRequest
import com.acquirer.pos.sdk.PaymentType
import com.acquirer.pos.mockdata.create

val sdk: AcquirerPos = AcquirerPos.create()
sdk.initialize()                                              // inicia o SDK
val session = sdk.startPayment(PaymentRequest(amount = 5_000, type = PaymentType.CREDIT, installments = 1))
sdk.printer.print(listOf("COMPROVANTE", "VALOR 50,00"))       // impressora
```

O terminal real (Ingenico, Sunmi) será uma distribuição própria, com o mesmo contrato: o app troca a dependência, sem mudar código. O `sdk-terminal` nunca aparece para o app.

## Documentação por módulo

Cada pasta de módulo tem um `IMPLEMENTATION.md` com a tabela de arquivos e o que cada um faz. Exemplo: `pos-sdk/modules/payment/IMPLEMENTATION.md`.

## Como rodar

Requisitos: JDK 17 ou superior (testado com o JBR 25 do Android Studio) e acesso ao Maven Central.

```bash
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"   # ajuste para seu JDK
./gradlew test
```

Resultado da última execução: **152 testes, 0 falhas** (módulo `pos-sdk/tests`).

## Uso pelo app

O app depende só de `pos-sdk:contract` e da distribuição (`pos-sdk:simulation` hoje). No terminal real, a distribuição do fabricante entrega as fontes (fase 4).

```kotlin
// Desenvolvimento: terminal simulado (pos-sdk:mock-data). Em produção, o mesmo tipo vem de sdk-sunmi.
val terminal = SimulatedTerminal()
val sdk: AcquirerPos = terminal.sdk

when (val init = sdk.initialize()) {
    is InitResult.Ready -> Unit          // init.warnings: CAPK expirando, tabela antiga, etc.
    is InitResult.Blocked -> showBlocked(init.reason)
    is InitResult.Failed -> retry()
}

val session = sdk.startPayment(PaymentRequest(amount = 5_000, type = PaymentType.CREDIT, installments = 3))
launch { session.events.collect { event -> render(event) } }   // o app desenha a UI
when (val result = session.await()) {
    is PaymentResult.Approved -> print(result.receipt)          // PAN mascarado, sem trilha
    is PaymentResult.Declined -> showDeclined(result.reason)
    is PaymentResult.NotCompleted -> showPending(result.id)     // reversão já agendada
    is PaymentResult.Failed -> showError(result.error)
    PaymentResult.Cancelled -> Unit
}
```

Escolha de aplicação: quando o cartão tem mais de uma aplicação, o evento `PaymentEvent.SelectApplication` chega pela sessão e o app responde com `session.answer(AppSelectionAnswer(index))`. `session.cancel()` só tem efeito antes do envio ao host.

Para montar um terminal com dados próprios (cartão, backend ou config diferentes), use `SimulatedTerminal(chip = ChipProfile(...), config = ..., tables = ...)` e os fakes expostos em `terminal.host`, `terminal.device` e `terminal.kernel`.

## Mapeamento: spec → código

| Tema da spec | Onde está | Testes |
|---|---|---|
| BER-TLV, tags de 1 e 2+ bytes, length curto/longo, templates, padding (Annex B) | `shared/emv/Tlv.kt` | `TlvTest` |
| Tags usadas (Annex A) | `shared/emv/Tags.kt` | `OnlineDataAndTablesTest` |
| TVR (5 bytes) e TSI (2 bytes), posições dos bits (Annex C5/C6) | `shared/emv/Registers.kt` | `RegistersTest` |
| Análise de ação do terminal: Denial, Online, Default (§10.7) | `shared/emv/TerminalActionAnalysis.kt` | `DecisionRulesTest` |
| Gerenciamento de risco: floor, seleção aleatória, velocidade (§10.6) | `shared/emv/TerminalRiskManagement.kt` | `DecisionRulesTest` |
| Restrições de processamento: versão, usage control, datas (§10.4, Table 36) | `shared/emv/ProcessingRestrictions.kt` | `DecisionRulesTest` |
| CID (Table CCD 3): AAC/TC/ARQC, advice (b4), motivo | `shared/emv/Cryptogram.kt` | `DecisionRulesTest` |
| Lista CVM (8E), regras CV (Annex C3), CVM Results (9F34) e processamento (§10.5) | `shared/emv/Cvm.kt` | `CvmTest` |
| Invariantes 4 e 5 do §6.2: DE 55 íntegro, valor igual ao ARQC, sem PAN/trilha | `shared/emv/OnlineDataValidator.kt` | `OnlineDataAndTablesTest` |
| CAPK: checksum SHA-1 (RID, índice, módulo, expoente) e validade | `pos-sdk/modules/payment/terminal/domain/entity/EmvTables.kt`, `.../payment/terminal/domain/usecase/CapkPolicy.kt` | `EmvTablesTest`, `TerminalRepositorySsotTest`, `LifecycleScenariosTest` |
| Máquina de estados (§6.1) com transições explícitas | `pos-sdk/modules/payment/transaction/domain/entity/TxTransitions.kt` | `TxTransitionsTest` |
| Venda com write-ahead, Unknown → reversão, chip recusa após aprovação (§6.2) | `modules/payment/domain/usecase/SaleUseCase.kt` | `PaymentScenariosTest`, `InvariantsTest` |
| Cancelamento (VOID) com consulta de status antes de nova tentativa (§6.3) | `SaleUseCase.voidSale` | `LifecycleScenariosTest` |
| Recovery ao iniciar (§6.4) | `pos-sdk/modules/payment/transaction/domain/usecase/RecoverTransactionsUseCase.kt` | `LifecycleScenariosTest` |
| Outbox: chave idempotente, reversões antes, backoff até 15 min, dead letter (§11.2) | `pos-sdk/modules/payment/transaction/domain/usecase/DrainOutboxUseCase.kt` | `LifecycleScenariosTest` |
| PendingSync com reversão atrasada (§6.4) | `SaleUseCase.sale` | `LifecycleScenariosTest` |
| Tabelas e configuração assinadas; última versão válida se a assinatura falhar (§4.2, §5) | `pos-sdk/modules/payment/terminal/data/repository/TerminalRemoteRepositoryImpl.kt`, `pos-sdk/modules/payment/terminal/domain/entity/EmvTables.kt`, `pos-sdk/modules/payment/terminal/domain/entity/TerminalConfig.kt` | `LifecycleScenariosTest` |
| Fechamento de lote (§11.3) | `CloseBatchUseCase` | `LifecycleScenariosTest` |
| Logger com lista branca; PAN nunca em log (§12.2) | `shared/security/SecureLogger.kt` | `SecurityTest`, `PaymentScenariosTest` |
| Mascaramento 6+4 e detecção de PAN por Luhn (§3.2) | `shared/security/SecureLogger.kt` (`PanMasker`, `PanDetector`) | `SecurityTest` |
| Estado BLOCKED por integridade ou versão mínima (§4, §12.1) | `InitializeTerminalUseCase` | `LifecycleScenariosTest` |
| Uma operação por vez, `Busy` (§3.5) | `OperationCommand` (`Mutex`) em `pos-sdk/implementation` | `PaymentScenariosTest` |

### Fluxo do diagrama (steps 1 a 11)

| Step | Implementação |
|---|---|
| 1. Carregar tabelas | `initialize()`: `TerminalModule` → `CardRepository.loadEmvTables` |
| 2. Iniciar venda | `SaleUseCase.sale`: `STARTED` gravado antes de qualquer I/O |
| 3. Ler cartão | `DeviceRepository.waitCard` (fase 4: AIDL) |
| 4. Identificar bandeira | `CardSnapshot.brand` vindo do kernel (BIN → AID) |
| 5. Senha | Fora desta fase: o PIN pad é do fabricante (ver pendências) |
| 6. Gerar ARQC | `KernelRepository.start` + `OnlineDataValidator` antes de qualquer envio |
| 7. Pedir autorização | `SALE: SENT` gravado, depois `AcquirerDatasource.authorize` com timeout |
| 8. Receber resposta e fechar no chip | `KernelRepository.complete(HostEmvResult)` |
| 9. Confirmar | Outbox `CONFIRMATION` → `AcquirerDatasource.confirm` → `CONFIRMED` |
| 10. Falha/reversão | Outbox `REVERSAL` → `AcquirerDatasource.reverse` → `REVERSED` |
| 11. Fim do dia | `closeBatch` (vendas e cancelamentos do dia) |

## Decisões de projeto

- **O kernel EMV é uma porta.** A spec exige kernel certificado L2 do fabricante, e o SDK não executa APDU. O núcleo implementa as regras da spec como referência e as usa para **validar** o que sai do kernel (DE 55, valor, CID). O `FakeKernel` usa essas mesmas regras para decidir, então os testes exercitam o comportamento da TAA de verdade.
- **Sem aprovação offline.** A política é online em toda venda (`forceOnline` liga o bit "Merchant forced transaction online" na TVR). Se o chip devolver TC após `UnableToGoOnline`, o caso é registrado como defeito (`offline_tc_after_unable_online`); a configuração de TAC-Default deve ter os bits protetores do §10.7 (nota 18).
- **Incerteza nunca vira resultado.** `HostCall.Unknown` gera `NotCompleted` e reversão agendada. Nenhuma autorização é repetida automaticamente: nova tentativa é nova venda com novo `transactionId`.
- **Timeout depois do envio é Unknown.** O `withTimeout` do host só devolve `NotSent` quando o adapter confirma que a requisição não saiu.
- **Estados públicos são visão síncrona.** `AcquirerPos.state` lê o estado do núcleo no momento da chamada (sem defasagem de `stateIn`).
- **Lote.** O lote soma vendas aprovadas do dia (inclusive as depois canceladas) menos os cancelamentos, e `count` é o número de itens (vendas + cancelamentos).
- **Cancelamento só antes do envio.** `PaymentSession.cancel()` interrompe a espera do cartão ou a escolha de aplicação; depois do envio ao host, é ignorado.

## Desvios em relação ao documento de arquitetura

| Doc | Aqui | Motivo |
|---|---|---|
| `AcquirerPos.create(context: Context)` | `AcquirerPos.create(modules)` | Este módulo é JVM puro. O factory Android entra com o artefato `sdk-sunmi` |
| `initialize(config: SdkConfig)` | `initialize()` | O serial vem do dispositivo; a configuração vem do backend |
| `fun diagnostics(): Diagnostics` | `suspend fun diagnostics()` | Os contadores da outbox são lidos do armazenamento |
| `PaymentRequest.installmentPlan` | não implementado | Parcelamento pelo lojista ou emissor entra com a regra da bandeira |
| `SyncOrchestrator` com WorkManager | `syncNow()` manual | WorkManager é específico de Android (fase 2) |
| `AcquirerPos.create(context: Context)` (app) | `AcquirerPos.create(modules)`, chamado pelo integrador | O app não monta o SDK: o integrador monta os módulos com as fontes reais |

## Pendências

Fora desta entrega, na ordem do roadmap (doc §18):

- **Fase 2**: `storage-room` (Room + SQLCipher, nova fonte de dados dos módulos `transaction` e `terminal`, migrações testadas); o estado `SYNCING` ainda não é emitido; agendamento periódico da outbox.
- **Fase 3**: `host-http` (HTTPS + mTLS, pinning, circuit breaker, classificação de resposta), registro do terminal com certificado de dispositivo, verificação de assinatura assimétrica (o `HmacSigner` do `FakeHost`, no módulo `acquirer`, é só para simulação).
- **Fase 4 e 5**: `device-sunmi` e `device-ingenico` com testes de contrato, pré-L3 e L3. Impressora, PIN pad (`PinPadPort`) e aproximação.
- **Fase 6**: cancelamento com verificação de cartão pela regra da bandeira, aproximação com limites, voucher, fechamento completo.
- **Fase 7**: observabilidade (métricas, heartbeat), fazenda de terminais no CI.
- **Fallback para tarja** (só após `ChipReadFailure`, §12.1): não implementado; o `FailureReason.ChipReadFailure` é tratado como `CardNotSupported`.
- **Chaves de produção**: o `HmacSigner` e a chave de teste ficam no `FakeHost` (módulo `acquirer`). Produção usa assinatura assimétrica com chave pública fixada no app.

## Segurança

- PAN completo, trilha e TLV completo nunca são gravados nem logados. O `SecureLogger` só aceita campos da lista branca (`LogFields.allowed`) e, em testes (`strict`), quebra o build se um valor parecer PAN.
- O `emvData` enviado ao host é validado: PAN (5A), trilha 2 (57) e trilha 2 de dados (9F6B) são proibidos.
- Tabelas e configuração só são aceitas com assinatura válida. Uma versão inválida nunca substitui a última válida.
- Nenhuma dependência de rede ou de fabricante entra em `shared` nem nos módulos de negócio (`transaction`, `terminal`, `payment`): são Kotlin puro, testáveis na JVM.

## Avisos

Este código implementa regras públicas da EMVCo para estudo e para servir de base de um SDK real. Não é um kernel certificado. Homologação (L2/L3) é responsabilidade da adquirente, por modelo de terminal, versão e host, com ferramenta qualificada.
# acquirer-pos-sdk
