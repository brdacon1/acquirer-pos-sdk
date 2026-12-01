# Acquirer POS SDK (Kotlin): arquitetura de referência

> SDK de pagamento presencial de uma grande adquirente para terminais Android POS (**Sunmi** e **Ingenico** na primeira fase).
> Este documento cobre **apenas o SDK** (biblioteca). O app que vai consumi-lo será planejado depois; aqui ficam só o contrato público que esse app usará.

---

## 0. Escopo e premissas

**O SDK é responsável por**
- Inicializar o terminal: registro, certificado do dispositivo, tabelas EMV, recuperação de pendências.
- Executar operações: venda (crédito, débito, voucher), cancelamento, consulta de status, fechamento de lote.
- Orquestrar o fluxo EMV pelo **kernel do fabricante** (certificado L1/L2), por contato e aproximação.
- Garantir consistência: idempotência, reversão automática, fila offline, conciliação.
- Segurança, logs seguros, métricas e telemetria.

**Fora do escopo do SDK**
- UI e fluxo de telas: o SDK emite **eventos**; o app decide como desenhar.
- Distribuição de APK: é do TMS. O SDK só reporta versões e recebe configuração.
- Kernel EMV e comunicação APDU: são do fabricante.
- ISO 8583: é do backend. O SDK fala JSON com o backend da adquirente.

**Premissas honestas**
- Os nomes de métodos de Sunmi e Ingenico nos adapters (seção 8) são **ilustrativos**. Devem ser mapeados para a versão do SDK entregue por cada fabricante (normalmente sob contrato).
- O SDK foi desenhado para passar na **homologação L3**, mas a aprovação é da adquirente, por modelo de terminal + versão do app + host, com ferramenta qualificada e roteiros de cada bandeira.
- "Qualquer cartão EMV" significa: qualquer cartão cujo AID e CAPK estejam nas tabelas distribuídas pelo backend.

**Princípios**
1. Correto → seguro → resiliente sob carga → testado → rápido → enxuto.
2. Núcleo único; fabricantes, rede e armazenamento entram por portas (Ports & Adapters).
3. Nenhum tipo de fabricante ou de rede atravessa para o núcleo (camada anticorrupção).
4. O SDK nunca vê PAN, trilha ou senha em claro.
5. Toda abstração tem pelo menos duas implementações reais (fabricante A, fabricante B, fake).

---

## 1. Visão geral

```
┌──────────────────────────── Terminal POS (Android) ────────────────────────────┐
│  App consumidor (fora deste documento)                                         │
│        │ API pública Kotlin (suspend + Flow)                                   │
│        ▼                                                                       │
│  ┌───────────────────────────── Acquirer POS SDK ─────────────────────────────┐ │
│  │ sdk-api          Fachada pública, modelos públicos, versionamento         │ │
│  │ sdk-core         Casos de uso, TransactionEngine, Recovery, regras         │ │
│  │ sdk-ports        Interfaces (device, host, storage, crypto, clock...)      │ │
│  │ ───────────────── adapters ─────────────────────────────────────────────── │ │
│  │ device-sunmi │ device-ingenico │ device-fake   (ACL do fabricante)         │ │
│  │ host-http    (HTTPS + mTLS)    │ storage-room (SQLCipher)                  │ │
│  │ security     (Keystore, logger, integridade)  │ telemetry                 │ │
│  └────┬───────────────────────────────────────────────────────────────────────┘ │
│       │ AIDL (local)                                                           │
│       ▼                                                                        │
│  Serviço do fabricante → processador seguro → leitor / PIN pad / chip          │
└────────────────────────────────────────────────────────────────────────────────┘
        │ HTTPS + mTLS (JSON)
        ▼
  Backend da adquirente: autorizador, TMS/configuração, HSM, telemetria
        │ ISO 8583 sobre TCP (link dedicado)
        ▼
  Bandeira → Emissor
```

| Trecho | Protocolo | Responsável |
|---|---|---|
| App ↔ SDK | API Kotlin (mesmo processo) | SDK |
| SDK ↔ fabricante | AIDL / Binder | adapter do fabricante |
| Fabricante ↔ chip | APDU | kernel do fabricante |
| SDK ↔ backend | HTTPS + mTLS, JSON | `host-http` |
| Backend ↔ bandeira ↔ emissor | ISO 8583 / TCP | backend |

---

## 2. Módulos e distribuição

```
acquirer-pos-sdk/
├── sdk-api/            # superfície pública: AcquirerPos, modelos, eventos, erros públicos
├── sdk-core/           # Kotlin puro: casos de uso, state machine, regras, recovery
├── sdk-ports/          # interfaces internas
├── device-sunmi/       # adapter Sunmi
├── device-ingenico/    # adapter Ingenico
├── device-fake/        # adapter simulado (testes e desenvolvimento do app)
├── host-http/          # autorizador, configuração, telemetria (OkHttp)
├── storage-room/       # Room + SQLCipher: transações, outbox, tabelas, contadores
├── security/           # Keystore, mTLS, logger seguro, detecção de ambiente hostil
├── telemetry/          # métricas, eventos, heartbeat
└── sdk-bom/            # BOM com versões alinhadas
```

**Dependências**

```
sdk-api → sdk-core → sdk-ports ← (device-*, host-http, storage-room, security, telemetry)
```

- `sdk-core` e `sdk-ports` são **Kotlin puro** (sem Android, sem fabricante, sem rede): todo o fluxo é testável na JVM.
- Nada do `sdk-core` é público. O app só enxerga `sdk-api`.

**Artefatos publicados (Maven privado)**

| Artefato | Conteúdo |
|---|---|
| `com.acquirer.pos:sdk-api` | API pública |
| `com.acquirer.pos:sdk-sunmi` | core + adapters + `device-sunmi` |
| `com.acquirer.pos:sdk-ingenico` | core + adapters + `device-ingenico` |
| `com.acquirer.pos:sdk-fake` | core + `device-fake` + host simulado (para o time do app desenvolver sem terminal) |

Um artefato por fabricante (e um flavor por fabricante no app) porque: cada fabricante pode exigir assinatura própria do APK, SDKs de fabricante podem conflitar (libs nativas) e a homologação é por modelo.

**Versionamento**: SemVer. A `sdk-api` é estável dentro de uma major; mudanças incompatíveis só em major nova, com período de depreciação. A versão do SDK vai em todo request, log e heartbeat.

---

## 3. API pública

### 3.1 Fachada

```kotlin
// sdk-api
interface AcquirerPos {
    val state: StateFlow<SdkState>                       // NOT_INITIALIZED, INITIALIZING, READY, BUSY, SYNCING, BLOCKED

    suspend fun initialize(config: SdkConfig): InitResult
    fun startPayment(request: PaymentRequest): PaymentSession
    fun startCancellation(request: CancellationRequest): PaymentSession
    suspend fun transactionStatus(id: TransactionId): TransactionInfo?
    suspend fun closeBatch(): BatchResult
    suspend fun syncNow(): SyncResult                    // tabelas, config, outbox
    fun diagnostics(): Diagnostics                       // versões, pendências, último sync
    suspend fun shutdown()

    companion object {
        fun create(context: Context): AcquirerPos = AcquirerPosFactory.create(context)  // escolhe o adapter do artefato
    }
}
```

### 3.2 Sessão de pagamento (eventos para a UI)

```kotlin
interface PaymentSession {
    val events: Flow<PaymentEvent>          // o app desenha a UI a partir daqui
    suspend fun await(): PaymentResult      // resultado final
    fun answer(selection: AppSelectionAnswer)
    fun cancel()                            // só tem efeito antes do envio ao host
}

sealed interface PaymentEvent {
    data object WaitingCard : PaymentEvent
    data class CardDetected(val mode: EntryMode) : PaymentEvent
    data class SelectApplication(val options: List<CardApplication>) : PaymentEvent
    data class EnterPin(val attemptsLeft: Int?) : PaymentEvent   // o PIN pad seguro desenha o teclado
    data object Processing : PaymentEvent                       // consultando o host
    data object RemoveCard : PaymentEvent
    data class Message(val code: MessageCode) : PaymentEvent    // ex.: TRY_AGAIN, USE_CHIP, SEE_PHONE
}

sealed interface PaymentResult {
    data class Approved(val receipt: ReceiptData) : PaymentResult
    data class Declined(val id: TransactionId, val reason: DeclineReason) : PaymentResult
    data class NotCompleted(val id: TransactionId) : PaymentResult  // incerteza: reversão já agendada
    data class Failed(val error: SdkError) : PaymentResult          // não foi ao host
    data object Cancelled : PaymentResult
}
```

- `ReceiptData` traz só dados permitidos: PAN mascarado, bandeira, AID, NSU do host, código de autorização, valor, data, modo de entrada. O app formata e imprime.
- O SDK **não** devolve PAN completo, trilha, TLV ou PIN em nenhuma API.

### 3.3 Requisições

```kotlin
data class PaymentRequest(
    val amount: Long,                       // centavos, > 0
    val type: PaymentType,                  // CREDIT, DEBIT, VOUCHER
    val installments: Int = 1,
    val installmentPlan: InstallmentPlan = InstallmentPlan.MERCHANT,
    val externalReference: String? = null,  // id do app consumidor (consulta após queda)
)
```

Validação na fachada (falha rápida, sem tocar em hardware): valor > 0 e ≤ limite da config; parcelas dentro do permitido pelo tipo; tipo habilitado para o lojista.

### 3.4 Erros públicos

```kotlin
sealed interface SdkError {
    data object NotInitialized : SdkError
    data object Busy : SdkError                       // já existe operação em andamento
    data object TerminalBlocked : SdkError            // tamper, root, certificado revogado, versão bloqueada
    data object NoTables : SdkError
    data object PendingSync : SdkError                // reversões atrasadas impedem novas vendas
    data object CardNotSupported : SdkError
    data object CardBlocked : SdkError
    data object PinBlocked : SdkError
    data object CardRemoved : SdkError
    data object Timeout : SdkError
    data object HostUnavailable : SdkError
    data class InvalidRequest(val field: String) : SdkError
    data class Internal(val diagnosticId: String) : SdkError   // detalhe só nos logs
}
```

### 3.5 Threading e ciclo de vida

- Toda a API é `suspend` ou `Flow`; nada bloqueia a main thread.
- Um `CoroutineScope` interno com `SupervisorJob`; operações longas sobrevivem à rotação de tela (o app observa a sessão de novo pelo `TransactionId`).
- **Uma operação de pagamento por vez** (`Mutex`); a segunda recebe `Busy`.
- `initialize()` é idempotente; chamadas concorrentes esperam a primeira.

---

## 4. Inicialização e ciclo de vida do terminal

```
initialize()
  1. Integridade do ambiente (root, debug, hook, assinatura do APK)      → BLOCKED se falhar
  2. Conectar ao serviço do fabricante (AIDL) e ler serial/modelo/versões
  3. Credencial do dispositivo (mTLS):
       primeira vez → registro (seção 4.1)
       depois       → certificado na Android Keystore; renova antes de vencer
  4. Recovery: resolve transações interrompidas (seção 6.4)
  5. Sincroniza config + tabelas EMV (com fallback para a última válida)
  6. Carrega tabelas no kernel
  7. Agenda workers: outbox, heartbeat, sync periódico
  8. state = READY
```

### 4.1 Registro do terminal (onboarding)

1. O app fornece um **código de ativação** de uso único (gerado no backoffice para aquele lojista).
2. O SDK gera um par de chaves na **Android Keystore** (não exportável, de preferência com StrongBox/TEE).
3. Envia um CSR + serial + modelo + código de ativação para `POST /v1/terminals/activate`.
4. O backend valida, associa terminal ↔ lojista e devolve o **certificado do dispositivo** (curta duração, ex.: 90 dias) e a config inicial.
5. Daqui em diante, toda chamada usa **mTLS** com esse certificado. O backend pode **revogar** o certificado (terminal roubado), e o SDK passa a `BLOCKED`.

### 4.2 Configuração remota

```kotlin
data class TerminalConfig(
    val version: Int,
    val merchant: MerchantInfo,               // nome, CNPJ, MCC (para comprovante e regras)
    val enabledTypes: Set<PaymentType>,
    val limits: Limits,                       // valor máx., parcelas máx.
    val timeouts: Timeouts,                   // cartão, PIN, host
    val features: Map<String, Boolean>,       // feature flags (ex.: contactless, fallback)
    val logLevel: LogLevel,                   // pode subir para DEBUG por terminal, com expiração
    val minSdkVersion: String,                // abaixo disso: BLOCKED até atualizar
)
```

Config e tabelas vêm **assinadas** pelo backend; o SDK verifica a assinatura antes de usar e mantém a última versão válida se o download falhar.

---

## 5. Tabelas EMV

Origem: a bandeira entrega CAPKs e regras à adquirente → o backend versiona → o SDK baixa, verifica, grava cifrado e carrega no kernel. Nada é consultado em tempo real.

```kotlin
data class EmvTables(
    val version: Int,
    val aids: List<AidConfig>,                // inclui TACs (Denial/Online/Default), floor limit, versão
    val capks: List<Capk>,                    // RID, índice, módulo, expoente, checksum, validade
    val terminal: TerminalParams,             // 9F1A, 5F2A, 9F33, 9F40, 9F35
    val contactless: Map<String, ClLimits>,   // limites por bandeira/kernel
    val tagsByBrand: Map<String, List<String>>,
    val binRules: List<BinRule>,              // ex.: faixa de voucher não aceita em crédito
)

class TableManager(/* source, store, kernel, verifier, clock */) {
    suspend fun sync(): SyncOutcome {
        val remote = source.fetch(currentVersion())                 // HTTPS GET
        if (remote is HostCall.Ok && remote.value != null) {
            if (!verifier.isValid(remote.value)) return SyncOutcome.InvalidSignature
            store.save(remote.value)                                 // SQLCipher
        }
        val tables = store.current() ?: return SyncOutcome.NoTables
        val usable = tables.withoutExpiredOrCorruptCapks(clock.today())
        kernel.loadTables(usable)                                    // AIDL: addAid / addCapk
        alerts.capksExpiringWithin(usable, days = 30)                // vira evento de telemetria
        return SyncOutcome.Loaded(tables.version)
    }
}
```

Regras:
- Sem tabela válida → não transaciona.
- CAPK vencida ou com checksum inválido → não é carregada (e gera alerta).
- Mudança de TAC, capacidades ou limites altera comportamento homologado: liberar por grupos e avaliar necessidade de L3.

---

## 6. Motor de transação

### 6.1 Estados

```
STARTED ─► CARD_READ ─► SENT ─┬─ host aprova ─► HOST_APPROVED ─┬─ chip TC ─► APPROVED ─► CONFIRMED
                              │                                └─ chip AAC / cartão removido ─► PENDING_REVERSAL ─► REVERSED
                              ├─ host nega ──► DECLINED
                              └─ incerto ────► PENDING_REVERSAL ─► REVERSED
(qualquer erro antes de SENT) ─► FAILED   — nada a desfazer
```

Persistência é **write-ahead**: o estado é gravado **antes** de cada efeito externo (ler cartão, chamar o host, concluir no chip).

### 6.2 Fluxo de venda

```kotlin
class SaleUseCase(
    private val device: DevicePort, private val kernel: EmvKernel, private val host: Authorizer,
    private val store: TransactionStore, private val outbox: Outbox, private val tables: TableStore,
    private val ids: IdGenerator, private val events: EventSink, private val log: SecureLogger,
) {
    suspend fun run(req: PaymentRequest): PaymentResult {
        val cfg = tables.current() ?: return PaymentResult.Failed(SdkError.NoTables)
        val tx = store.create(ids.transactionId(), store.nextNsu(), req, cfg.version)   // STARTED

        events.emit(PaymentEvent.WaitingCard)
        val mode = device.waitCard(cfg.allowedModes(req), timeout = cfg.timeouts.card)
            .onFailure { return fail(tx, it) }

        val online = kernel.start(EmvStart(req, mode), KernelCallbacks(events, device, cfg, req))
            .onOffline { return finishOffline(tx, it) }                // AAC no 1º GENERATE AC ou erro
        store.markCardRead(tx, online.maskedPan, online.aid, online.brand)

        val emvData = kernel.readTags(cfg.tagsByBrand.getValue(online.brand))   // bloco TLV intacto
        store.markSent(tx)                                                       // SENT antes da rede
        events.emit(PaymentEvent.Processing)

        return when (val r = host.authorize(AuthorizationRequest.of(tx, online, emvData, cfg))) {
            is HostCall.Ok       -> conclude(tx, r.value)
            is HostCall.Rejected -> declineAtHost(tx, r)
            HostCall.NotSent     -> fail(tx, SdkError.HostUnavailable)          // não saiu: nada a desfazer
            HostCall.Unknown     -> uncertain(tx)                               // saiu e não sei: reverter
        }.also { events.emit(PaymentEvent.RemoveCard); device.waitRemoval() }
    }

    private suspend fun uncertain(tx: Tx): PaymentResult {
        store.markPendingReversal(tx, Reason.HOST_TIMEOUT)
        outbox.enqueueReversal(tx)
        kernel.complete(HostEmvResult.unableToGoOnline())   // chip encerra sem aprovação
        return PaymentResult.NotCompleted(tx.id)
    }

    private suspend fun conclude(tx: Tx, r: AuthorizationResponse): PaymentResult {
        if (!r.approved) {
            kernel.complete(HostEmvResult.declined(r))
            store.markDeclined(tx, r.responseCode)
            return PaymentResult.Declined(tx.id, DeclineReason.from(r.responseCode))
        }
        store.markHostApproved(tx, r.hostNsu, r.authCode)
        return when (kernel.complete(HostEmvResult.approved(r))) {    // 2º GENERATE AC
            KernelOutcome.Approved -> {
                store.markApproved(tx)
                outbox.enqueueConfirmation(tx)
                PaymentResult.Approved(ReceiptData.from(tx, r))
            }
            else -> {                                                 // chip recusou ou cartão removido
                store.markPendingReversal(tx, Reason.CHIP_DECLINED)
                outbox.enqueueReversal(tx)
                PaymentResult.Declined(tx.id, DeclineReason.CARD)
            }
        }
    }
}
```

**Invariantes** (cada um coberto por teste):
1. Nenhum caminho termina com o host aprovado e o terminal sem `APPROVED` **ou** reversão agendada.
2. `Unknown` nunca vira aprovado nem negado.
3. O resultado final vale pelo chip.
4. `emvData` não é alterado entre o kernel e o host.
5. O valor enviado ao host é o mesmo do `EmvStart` (o mesmo que entrou no ARQC).

### 6.3 Cancelamento (estorno de venda do dia)

Mesmo motor, com operação `VOID`: busca a transação original (por `TransactionId` ou NSU do host), exige o cartão quando a regra da bandeira pedir, envia `POST /v1/cancellations` com `Idempotency-Key`, trata `Unknown` com consulta de status antes de qualquer nova tentativa.

### 6.4 Recovery (ao iniciar e periodicamente)

| Estado encontrado | Ação |
|---|---|
| `STARTED`, `CARD_READ` | `FAILED` (não foi ao host) |
| `SENT`, `HOST_APPROVED`, `PENDING_REVERSAL` | reversão na outbox |
| `APPROVED` sem confirmação | confirmação na outbox |
| `REVERSED`, `CONFIRMED`, `DECLINED`, `FAILED` | nada |

Se houver reversões pendentes há mais de N minutos (config), o SDK vai para `SYNCING` e recusa novas vendas com `PendingSync` até resolver.

---

## 7. Portas internas

```kotlin
interface DevicePort {
    suspend fun waitCard(modes: Set<EntryMode>, timeout: Duration): Outcome<EntryMode>
    suspend fun waitRemoval()
    fun cancelWait()
    fun info(): DeviceInfo                      // serial, modelo, firmware, versão do kernel, tamper status
    val printer: PrinterPort?                   // null se o modelo não tem impressora
}

interface EmvKernel {
    suspend fun loadTables(tables: EmvTables): Outcome<Unit>
    suspend fun start(tx: EmvStart, callbacks: KernelCallbacks): KernelStart   // Online(request) | Offline(outcome)
    suspend fun complete(result: HostEmvResult): KernelOutcome
    suspend fun readTags(tags: List<String>): ByteArray
}

interface PinPadPort { suspend fun capture(kind: PinKind, timeout: Duration): PinResult }

interface Authorizer {
    suspend fun authorize(req: AuthorizationRequest): HostCall<AuthorizationResponse>
    suspend fun cancel(req: CancellationRequest): HostCall<CancellationResponse>
    suspend fun confirm(id: TransactionId): HostCall<Unit>
    suspend fun reverse(req: ReversalRequest): HostCall<Unit>
    suspend fun status(id: TransactionId): HostCall<RemoteStatus>
    suspend fun closeBatch(summary: BatchSummary): HostCall<BatchReconciliation>
}

sealed interface HostCall<out T> {
    data class Ok<T>(val value: T) : HostCall<T>
    data class Rejected(val code: String) : HostCall<Nothing>    // resposta clara de erro (4xx)
    data object NotSent : HostCall<Nothing>                      // falhou antes de enviar
    data object Unknown : HostCall<Nothing>                      // enviado e sem resposta confiável (timeout, 5xx)
}

interface TransactionStore { /* create, mark*, pending, nextNsu (atômico), byDay */ }
interface Outbox { /* enqueueReversal, enqueueConfirmation, due, done, retryLater, deadLetter */ }
interface Clock { fun now(): Instant }          // sincronizado com o backend (seção 11.4)
```

---

## 8. Adapters de fabricante (ACL)

Cada adapter implementa `DevicePort`, `EmvKernel`, `PinPadPort` e `PrinterPort`, e traduz tipos, callbacks e códigos de erro do fabricante para o domínio.

> **Nomes ilustrativos.** Mapear para o SDK real do fabricante.

```kotlin
// device-sunmi
internal class SunmiEmvKernel(private val svc: SunmiServices) : EmvKernel {
    override suspend fun loadTables(tables: EmvTables) = vendorCall {
        svc.emv.deleteAllAids(); svc.emv.deleteAllCapks()
        tables.aids.forEach { svc.emv.addAid(it.toSunmi(tables.terminal)) }
        tables.capks.forEach { svc.emv.addCapk(it.toSunmi()) }
        svc.emv.setTerminalParam(tables.terminal.toSunmi())
    }
    override suspend fun start(tx: EmvStart, callbacks: KernelCallbacks) = suspendCancellableCoroutine { cont ->
        svc.emv.transactProcess(tx.toSunmi(), SunmiListenerBridge(callbacks, cont, ::translate))
    }
    override suspend fun complete(result: HostEmvResult) = awaitOutcome { svc.emv.importOnlineProcStatus(result.toSunmi()) }
    override suspend fun readTags(tags: List<String>) = svc.emv.getTlvList(tags)

    private fun translate(code: Int): KernelOutcome = when (code) {     // único lugar com código Sunmi
        SunmiCodes.CARD_REMOVED  -> KernelOutcome.Error(DeviceError.CardRemoved)
        SunmiCodes.APP_BLOCKED   -> KernelOutcome.Error(DeviceError.CardBlocked)
        SunmiCodes.NO_APP        -> KernelOutcome.Error(DeviceError.CardNotSupported)
        SunmiCodes.READ_FAIL     -> KernelOutcome.Error(DeviceError.ChipReadFailure)
        SunmiCodes.OFFLINE_DENY  -> KernelOutcome.Declined
        else -> KernelOutcome.Error(DeviceError.Vendor("SUNMI_$code"))
    }
}

// device-ingenico: mesma forma, com IngenicoServices / IngenicoCodes
```

**Capacidades por modelo** (`DeviceInfo.capabilities`): contato, aproximação, tarja, impressora, câmera (QR). O núcleo consulta capacidades, nunca o nome do modelo.

**Testes de contrato**: a mesma suíte abstrata roda contra `device-fake` (JVM) e contra cada adapter em terminal real. Um adapter novo só entra se passar.

---

## 9. Senha

- Capturada **só** pelo PIN pad seguro do fabricante (processador seguro). O SDK não desenha teclado.
- `PinResult.Online(pinBlock, ksn)` → vai ao backend; o HSM traduz (DUKPT).
- `PinResult.OfflineDone` → o kernel validou com o chip (comando VERIFY).
- Tentativas restantes vêm do chip e são repassadas no evento `EnterPin`.
- Timeout de PIN configurável; cancelamento do cliente → `Cancelled` (antes do host, nada a desfazer).

---

## 10. Comunicação com o backend

### 10.1 Endpoints usados pelo SDK

| Método | Endpoint | Uso | Idempotente |
|---|---|---|---|
| POST | `/v1/terminals/activate` | registro e certificado | por código de ativação |
| GET | `/v1/terminals/{serial}/config` | configuração | sim |
| GET | `/v1/terminals/{serial}/emv-tables?version=` | tabelas EMV | sim |
| POST | `/v1/authorizations` | autorização | `Idempotency-Key` = `transactionId` |
| POST | `/v1/cancellations` | cancelamento | `Idempotency-Key` |
| POST | `/v1/confirmations` | confirmação | por `transactionId` |
| POST | `/v1/reversals` | desfazimento | por `transactionId` |
| GET | `/v1/transactions/{id}` | consulta de status | sim |
| POST | `/v1/batches` | fechamento / conciliação | por `serial + data` |
| POST | `/v1/terminals/{serial}/heartbeat` | telemetria e versões | sim |
| POST | `/v1/terminals/{serial}/logs` | envio de logs em lote | por id do lote |

### 10.2 Autorização (exemplo)

```json
{
  "transactionId": "9b1c4f2e-…",
  "terminal": { "serial": "…", "nsu": 157, "sdkVersion": "2.3.0", "tablesVersion": 42, "configVersion": 17 },
  "operation": "SALE",
  "amount": 5000, "currency": "986", "type": "CREDIT", "installments": 1,
  "entryMode": "CHIP",
  "card": { "encrypted": "<blob do processador seguro>", "ksn": "…", "maskedPan": "541333******0012" },
  "pin":  { "block": "…", "ksn": "…" },
  "emvData": "9F2608…9F2701…",
  "timestamps": { "terminal": "2026-12-01T13:20:00-03:00" }
}
```

O backend aplica idempotência, grava, roda antifraude, traduz o PIN no HSM e converte para ISO 8583 (`emvData` → DE 55). **O SDK não conhece ISO 8583.**

### 10.3 Cliente

- OkHttp com **mTLS** (certificado do dispositivo na Keystore) e **pinning** do backend.
- Classificação da resposta em `HostCall`: rede caiu **antes** de enviar → `NotSent`; **depois** de enviar, timeout ou 5xx → `Unknown`; 4xx → `Rejected`.
- **Sem retry automático de autorização.** Incerteza vira reversão; nova tentativa é nova venda (novo `transactionId`).
- Retries com backoff exponencial + jitter **só** para operações idempotentes (config, tabelas, confirmação, reversão, heartbeat, logs).
- **Circuit breaker** por endpoint: após falhas seguidas, o SDK para de tentar por um intervalo e informa `HostUnavailable` rapidamente (evita filas de clientes esperando 30 s cada).
- Timeouts vindos da config (padrão: conexão 10 s, autorização 30 s).
- Compressão e payloads pequenos (redes 3G/4G instáveis no varejo).

### 10.4 Identificadores

| ID | Gerado por | Persistência |
|---|---|---|
| `transactionId` (UUID v4) | SDK, antes de qualquer I/O | Room |
| NSU do terminal (STAN) | SDK, contador atômico em transação de banco | Room |
| NSU do host | backend | Room (na resposta) |
| Código de autorização | emissor | Room (na resposta) |

---

## 11. Persistência, outbox e consistência

### 11.1 Banco local

- Room + **SQLCipher**; chave de banco cifrada pela Android Keystore.
- Tabelas: `transactions`, `outbox`, `emv_tables`, `config`, `counters`, `log_buffer`.
- Retenção: transações finalizadas por N dias (config); nunca apagar enquanto houver pendência na outbox.
- Migrações testadas: uma atualização do SDK **nunca** pode perder transações pendentes ou itens da outbox.

### 11.2 Outbox

```kotlin
@Entity data class OutboxItem(
    @PrimaryKey val key: String,          // "REV:<txId>" | "CNF:<txId>" — impede duplicar
    val kind: OutboxKind, val transactionId: String, val payload: String,
    val attempts: Int, val nextAttemptAt: Long, val createdAt: Long,
)
```

- Worker (WorkManager, exige rede) + disparo imediato após cada operação.
- Ordem: reversões antes de confirmações; mais antigas primeiro.
- `Ok` → remove e atualiza o estado; `Rejected` → dead letter + alerta; `Unknown`/`NotSent` → backoff (teto 15 min).
- Reversões atrasadas acima do limite bloqueiam novas vendas (`PendingSync`).

### 11.3 Conciliação

`closeBatch()` envia o resumo do dia (faixa de NSU, totais, itens). O backend compara e devolve divergências. O SDK não "corrige" sozinho: reenvia o que está na outbox e registra o resultado para análise.

### 11.4 Relógio

O SDK calcula o desvio entre o relógio do terminal e o do backend (cabeçalho `Date` das respostas). Datas de transação usam o relógio corrigido; desvio grande gera alerta (afeta validade de CAPK e datas do chip).

---

## 12. Segurança

### 12.1 Regras

**Nunca**
- logar, gravar ou devolver PAN completo, trilha (`57`), CVV, PIN/PIN block, chaves, o TLV completo;
- capturar senha fora do PIN pad seguro;
- alterar tags do `emvData` ou o valor depois do ARQC;
- fazer fallback para tarja fora de `ChipReadFailure`, sem marcação, ou com a feature desligada;
- aprovar com AAC do chip;
- aceitar config/tabelas sem assinatura válida;
- confiar em dados do app consumidor sem validar.

**Sempre**
- mTLS com certificado do dispositivo (Keystore/StrongBox) + pinning;
- SQLCipher com chave protegida pela Keystore;
- R8 com regras mínimas de keep (só a `sdk-api`);
- verificação de ambiente: root, depurador, hooks, assinatura do APK hospedeiro, status de tamper do fabricante → `BLOCKED`;
- certificado do dispositivo revogável pelo backend;
- `minSdkVersion` remoto para bloquear versões vulneráveis.

### 12.2 Logger seguro

```kotlin
object LogFields {   // lista branca: só estes campos podem ser logados
    val allowed = setOf("transactionId", "nsu", "hostNsu", "operation", "type", "amount", "entryMode",
        "aid", "brand", "maskedPan", "responseCode", "tvr", "tsi", "cvmResults", "cid",
        "state", "from", "to", "durationMs", "vendorCode", "sdkVersion", "tablesVersion", "configVersion")
}

class SecureLogger(private val buffer: LogBuffer, private val level: () -> LogLevel) {
    fun event(name: String, vararg fields: Pair<String, Any?>) {
        val safe = fields.filter { it.first in LogFields.allowed }
        check(safe.none { PanDetector.looksLikePan(it.second) }) { "PAN em log" }   // quebra em teste
        buffer.append(LogEvent(name, safe.toMap(), clock.now()))
    }
}
```

- Logs estruturados, sempre com `transactionId`; enviados em lote cifrado.
- Nível `DEBUG` ligado remotamente por terminal, com expiração automática.
- Crash reporter configurado para **não** capturar parâmetros/objetos de domínio.

---

## 13. Observabilidade

**Métricas** (enviadas no heartbeat e agregadas no backend por versão, modelo e região)
- taxa de aprovação, negação por código, `NotCompleted` por motivo;
- tempos: espera do cartão, EMV até online, latência do host, total;
- reversões criadas, resolvidas, em atraso; tamanho da outbox;
- falhas de leitura de chip e fallbacks;
- erros do fabricante por código;
- sync de tabelas: sucesso, versão carregada, CAPKs próximas de vencer.

**Heartbeat** (a cada 15 min e após eventos importantes): versões (SDK, app, kernel, firmware, tabelas, config), estado do SDK, pendências, bateria, rede, desvio de relógio, status de tamper.

**Rastreabilidade**: `transactionId` liga log do terminal, log do backend e mensagem ISO 8583 (via NSU/STAN).

---

## 14. Escalabilidade

No terminal o "scale" é de robustez (uma venda por vez, rede ruim, energia instável). No backend, de volume: centenas de milhares de terminais.

| Risco | Medida no SDK |
|---|---|
| Frota inteira baixando tabelas ao mesmo tempo | sync com jitter aleatório; `If-None-Match`/versão; pacotes servidos por CDN |
| Heartbeat sincronizado em pico | intervalo com jitter; envio em lote com logs |
| Tempestade de retries após queda do backend | backoff exponencial + jitter; circuit breaker; teto de tentativas por janela |
| Reversões acumuladas após incidente | outbox ordenada, idempotente, drenada com limite de concorrência |
| Atualização da frota | SDK compatível com config/tabelas da versão N-1 e N+1 (campos opcionais, schema versionado) |
| Novos fabricantes | novo adapter + testes de contrato; zero mudança no `sdk-core` |

---

## 15. Testes

| Nível | O quê | Onde |
|---|---|---|
| Unidade | casos de uso e state machine com fakes | JVM |
| Propriedades | invariantes da seção 6.2 sob sequências aleatórias de falhas | JVM |
| Contrato | mesma suíte contra `device-fake` e cada adapter | JVM + terminal |
| Integração | SDK + backend de homologação + cartões de teste | terminal |
| Caos | matar o processo em cada estado; cortar rede após `SENT`; remover cartão em cada callback; encher o disco | terminal + JVM |
| Migração | banco da versão N-1 com pendências → abre na versão N sem perda | instrumentado |
| Segurança | lint/regras que bloqueiam `Log.*` em módulos de domínio; teste do logger com PAN; análise do APK | CI |
| Pré-L3 | roteiros das bandeiras automatizados internamente | laboratório |
| L3 | ferramenta qualificada + roteiros oficiais, por modelo | laboratório / bandeiras |

Casos obrigatórios: timeout após envio; host aprova + chip AAC; cartão removido antes do 2º GENERATE AC; processo morto em `SENT`; reversão repetida (idempotência); CAPK vencida; tabela com assinatura inválida; operações concorrentes (`Busy`); PAN no logger; fallback só após falha de leitura; relógio com desvio grande; certificado revogado.

---

## 16. CI/CD do SDK

1. PR: build, unidade, propriedades, contrato (fake), lint de segurança, verificação de API pública (`binary-compatibility-validator`).
2. Main: publicação `-SNAPSHOT` no Maven privado.
3. Release candidate: testes de contrato e integração em **fazenda de terminais** (Sunmi e Ingenico reais, controlados remotamente).
4. Pré-L3 automatizado quando o diff tocar `sdk-core`, `device-*` ou tabelas.
5. Release: tag SemVer, changelog, artefatos assinados, SBOM (lista de dependências).
6. O app consumidor atualiza a dependência e segue o próprio rollout via TMS.

**Matriz de compatibilidade** publicada a cada release: versão do SDK × modelo × firmware × versão do SDK do fabricante × status L3.

---

## 17. Homologação L3: o que o SDK garante

- Fluxo EMV completo pelo kernel certificado, sem pular etapas.
- `emvData` intacto até o host; ARPC e scripts do emissor devolvidos ao chip.
- Valor e moeda consistentes entre o pedido e o ARQC.
- Reversão em todo cenário de incerteza e quando o chip recusa após aprovação.
- Fallback só nos casos permitidos e marcado.
- Capacidades declaradas iguais às reais.
- Versões rastreáveis em todo log, request e heartbeat.
- Núcleo isolado: mudanças fora de `sdk-core`, `device-*` e tabelas não alteram o comportamento homologado.

---

## 18. Roadmap

| Fase | Entrega |
|---|---|
| 1 | `sdk-api`, `sdk-core`, `sdk-ports`, `device-fake`, host simulado → o time do app já pode começar |
| 2 | `storage-room`, outbox, recovery, testes de propriedades e caos |
| 3 | `host-http`, registro/mTLS, config e tabelas assinadas |
| 4 | `device-sunmi` + contrato em terminal + pré-L3 + L3 Sunmi |
| 5 | `device-ingenico` + contrato + L3 Ingenico |
| 6 | cancelamento, aproximação com limites por bandeira, voucher, fechamento |
| 7 | observabilidade completa, circuit breaker, fazenda de terminais no CI |

---

## Glossário

| Sigla | Significado |
|---|---|
| AID | Identificador da aplicação no chip (ex.: crédito Mastercard) |
| AIDL | Chamada entre processos Android (SDK ↔ serviço do fabricante) |
| APDU | Bytes de comando/resposta entre terminal e chip (feito pelo kernel) |
| ARQC / ARPC | Criptograma do chip pedindo autorização / resposta assinada do emissor |
| TC / AAC | Criptograma final aprovado / negado |
| CAPK | Chave pública da bandeira para autenticar o cartão offline |
| CVM | Método de verificação do portador |
| DE 55 | Campo ISO 8583 com os dados do chip (montado no backend) |
| DUKPT / KSN | Uma chave por transação / identificador da chave usada |
| HSM | Cofre de criptografia no servidor |
| IAC / TAC | Regras de decisão do emissor (no cartão) / da adquirente (nas tabelas) |
| L1 / L2 / L3 | Certificação de hardware / kernel / solução completa |
| mTLS | TLS com certificado nos dois lados |
| NSU / STAN | Número sequencial da transação (DE 11) |
| PAN / BIN | Número do cartão / primeiros 6–8 dígitos |
| SQLCipher | SQLite cifrado |
| TLV | Formato Tag-Length-Value dos dados do chip |
| TMS | Sistema de gestão da frota |
| TVR / TSI | Registro de problemas / etapas executadas pelo terminal |
