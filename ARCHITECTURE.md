# Arquitetura do SDK (Kotlin)

Duas camadas, cada uma com contrato e implementação, e uma distribuição que monta tudo para um uso concreto.

## 1. Estrutura

```
acquirer-pos-sdk/
├── sdk-terminal/                              CAMADA DO FABRICANTE: nunca exposta, só o pos-sdk a usa
│   ├── terminal-contract/                     vocabulário, Outcome/guard, emv/, security/, datasources do terminal
│   └── modules/
│       ├── device/                            leitor, impressora e kernel EMV (repositórios, binds)
│       ├── hardware-simulator/                máquina simulada: fakes dos datasources
│       ├── ingenico/                          datasources do SDK Ingenico (a implementar)
│       └── sunmi/                             datasources do SDK Sunmi (a implementar)
│
└── pos-sdk/                                   O SDK QUE O APP CONSOME
    ├── contract/                              O QUE O APP IMPORTA (explicitApi): AcquirerPos, PaymentSession,
    │                                          Printer, modelos e vocabulário públicos
    ├── implementation/                        createAcquirerPos(AcquirerPosDependencies), DefaultAcquirerPos,
    │                                          montagem dos módulos e conversão para o público
    ├── modules/
    │   ├── acquirer/                          backend da adquirente: AcquirerDatasource e o FakeHost
    │   └── payment/                           pagamento inteiro, em três áreas:
    │       ├── (raiz)                         venda, cancelamento e lote (PaymentModule, SaleUseCase, CloseBatchUseCase)
    │       ├── transaction/                   registros, máquina de estados, outbox e recuperação
    │       └── terminal/                      configuração, tabelas, estado, inicialização e sincronismo
    ├── mock-data/                             distribuição com dados fixos: AcquirerPos.create()
    └── tests/                                 suíte
```

Dentro de cada módulo, a forma é sempre a mesma:

```
<feature>/
├── <Feature>Module.kt        injeção: recebe datasources e os módulos de que depende
├── data/datasource/          chamadas externas (interface e implementação real ou fake)
├── data/model/               formato externo (TLV, DTO), quando existe
├── data/repository/          repositório, só quando traduz, protege ou compõe
├── domain/entity/            modelos do domínio
├── domain/repository/        contrato de repositório, quando existe
└── domain/usecase/           regras de negócio
```

## 2. Módulos e dependências

| Módulo | Datasource (fake) | Repositório | Depende de |
|---|---|---|---|
| `terminal-contract` | interfaces `DeviceDatasource`, `KernelDatasource`, `PrinterDatasource`, `SystemDatasource` | — | nenhum (só coroutines) |
| `device` | — | `DeviceRepository`, `PrinterRepository`, `KernelRepository`, `CardRepository` | terminal-contract |
| `hardware-simulator` | `FakeDevice`, `FakeKernel`, `FakePrinter`, `FakeSystemDatasource` | — | device |
| `contract` | — | — | só coroutines |
| `acquirer` | `AcquirerDatasource` (`FakeHost`) | — | terminal-contract |
| `payment` | `TransactionDatasource`, `OutboxDatasource`, `TerminalDatasource` (fakes: `InMemory*`) | `TerminalRepository`, `TerminalRemoteRepository` | acquirer, device, terminal-contract |
| `implementation` | — | — | contract, acquirer, payment, device |
| `mock-data` | — | — | contract, implementation e os fakes |

O grafo não tem ciclo. Se um módulo precisar de outro que depende dele, o Gradle recusa a compilação. A saída é mover o tipo compartilhado para `terminal-contract` ou rever a fronteira.

## 3. Fluxo de chamada

```
app → contract (AcquirerPos)
        → implementation (DefaultAcquirerPos: delega, converte o vocabulário)
            → usecase (regra de negócio, em payment)
                → datasource direto (backend, storage, máquina)
                  ou repositório, quando há tradução, proteção de erro ou composição
```

Repositórios que existem hoje e por quê:
- `DeviceRepository`, `PrinterRepository`, `KernelRepository`: convertem exceção do fabricante em `Outcome`.
- `CardRepository`: compõe leitor e kernel no fluxo de venda.
- `TerminalRepository`: é o único caminho de escrita da configuração (fonte única de verdade).
- `TerminalRemoteRepository`: verifica assinatura e conteúdo antes de devolver a configuração.

Os demais datasources (backend, transação, outbox, configuração no storage) são usados diretamente pelos usecases, porque um repositório só repassando a chamada não agregava nada.

## 4. Injeção

A distribuição monta as fontes de dados e chama a fábrica. Nada é criado por dentro do SDK.

```kotlin
val sdk = createAcquirerPos(
    AcquirerPosDependencies(
        device = MeuLeitorDatasource(),
        printer = MinhaImpressoraDatasource(),
        kernel = MeuKernelDatasource(),
        system = SystemClockDatasource(),
        acquirer = HttpAcquirerDatasource(),
        transactions = RoomTransactionDatasource(),
        outbox = RoomOutboxDatasource(),
        terminal = RoomTerminalDatasource(),
    ),
)
```

Para simulação, `mock-data` faz essa mesma montagem com os fakes (`AcquirerPos.create()`).

## 5. Single Source of Truth

- **Configuração e tabelas**: `TerminalRepository` é o único caminho de escrita. Grava no storage e na memória no mesmo passo.
- **CAPK utilizável**: derivada por `CapkPolicy.usable(tables, today)` a cada uso. Nunca guardada como campo.
- **Estado BUSY**: derivado de `OperationCommand.running`. Não existe flag separada.
- **Estado da transação**: `TxTransitions` é a única tabela de transições. Cada efeito externo é precedido de gravação (write-ahead).

## 6. Regras

| # | Regra |
|---|---|
| 1 | O app só enxerga `pos-sdk/contract`. Esse módulo usa `explicitApi()`, então toda declaração pública tem visibilidade explícita |
| 2 | Usecase não conhece tela. A interação com quem chama é `PaymentHooks` (funções) |
| 3 | Chamada externa só existe em `data/datasource`. Mockada ou real, a forma é a mesma |
| 4 | Repositório só existe quando traduz, protege erro ou compõe. Repositório que só repassa não entra no projeto |
| 5 | Regra pura (TVR, TAA, CVM, CID) mora em `terminal-contract/emv` e não depende de módulo |
| 6 | Formato externo (TLV, DTO) fica em `data/model`. Entidade do domínio não tem JSON nem TLV |
| 7 | Um módulo contém tudo que se refere a ele: datasource, modelos, repositórios que existirem, usecases e injeção |
| 8 | Módulo não importa módulo que depende dele (sem ciclo) |
| 9 | Falha de hardware é devolvida como `Outcome`. `guard { }` converte exceção do datasource e repassa o cancelamento da coroutine |

## 7. Desvios conscientes

| Ponto | Decisão | Por quê |
|---|---|---|
| Repositórios de passagem | Removidos de `acquirer`, `transaction` e `system`. Os usecases usam o datasource direto | Repositório que só repassa não agregava nada e aumentava a cerimônia |
| Módulos de transação e terminal | Dentro de `payment`, como subpastas de feature | Estavam acoplados (transação e terminal se chamam). Separados criavam ciclo ou exigiam tipos duplicados |
| Sistema (relógio e log) | `CoreServices` mora em `payment`; o datasource fica em `terminal-contract` | Sem repositório próprio, o sistema virou só um datasource e um pacote de serviços |
| `AcquirerPos.create(context)` | `createAcquirerPos(dependencies)` (implementação) e `AcquirerPos.create()` (distribuição simulada) | O SDK é JVM puro. O factory Android entra com a distribuição do fabricante |
| `PaymentIo` | `PaymentHooks` (funções) no domínio | UI não entra no domínio |

## 8. Como criar um módulo novo

1. Criar a pasta com `build.gradle.kts` e declarar em `settings.gradle.kts`.
2. Criar `data/datasource/<Nome>Datasource.kt` (interface) e a implementação fake, se houver simulação.
3. Criar `domain/entity` e os usecases.
4. Criar um repositório apenas se ele traduzir, proteger erro ou compor. Caso contrário, o usecase usa o datasource.
5. Criar `<Feature>Module.kt` recebendo datasources e módulos de que depende.
6. Adicionar a fonte de dados em `AcquirerPosDependencies` (`pos-sdk/implementation`) e montar o módulo em `assemble`.
7. Criar o `IMPLEMENTATION.md` da pasta.
