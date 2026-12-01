# terminal-contract

Contrato do SDK do terminal. Só o `pos-sdk` usa esta camada. O fabricante (Ingenico, Sunmi) implementa os datasources; o app nunca importa este módulo.

**Depende de:** Nenhuma dependência de módulo. Depende só de coroutines.

## Arquivos

| Arquivo | O que faz |
|---|---|
| `Failure.kt` | Falha do núcleo (NotInitialized, Busy, TerminalBlocked, CardRemoved, Timeout, HostUnavailable, InvalidRequest, Internal...). Mapeada 1:1 para `SdkError` no contrato público. |
| `Outcome.kt` | `Outcome<T>` (Ok ou Failed) e `FailureReason`. Resultado de operação de dispositivo ou kernel sem exceção no fluxo normal. Também traz `guard { }`, o equivalente ao `Result` do Flutter: converte exceção do datasource em `Failed(Vendor)`, repassa cancelamento de coroutine, e `flatten()` para resultados embrulhados. |
| `Vocabulary.kt` | Vocabulário neutro do terminal: `TransactionId`, `PaymentType`, `EntryMode`, `DeviceCapability` e `DeviceInfo` (serial, modelo, capacidades). Sem tipo de fabricante ou de rede. |
| `device/DeviceDatasource.kt` | Datasource do leitor de cartão: `waitCard`, `waitRemoval`, `cancelWait`, `info` e `integrity`. O fabricante implementa; o simulador usa `FakeDevice`. |
| `device/IntegrityVerdict.kt` | Veredito de integridade do terminal (`Trusted` ou `Compromised` com motivo). Root, depurador, hook ou APK adulterado viram BLOCKED. |
| `device/PrinterDatasource.kt` | Datasource da impressora (`print(lines)` e `status()`) e o enum `PrinterState` (READY, PAPER_OUT, UNAVAILABLE). |
| `emv/Cryptogram.kt` | Decodifica e codifica o Cryptogram Information Data (tag 9F27): TC, ARQC, AAC e o bit de advice. Table CCD 3. |
| `emv/Cvm.kt` | Lista de métodos de verificação do portador (CVM List, tag 8E), regras CV e o processamento que gera o CVM Results (9F34). Annex C3 e Table 43. |
| `emv/Hex.kt` | Conversões de binário usadas por todo o EMV: hexadecimal, BCD e datas EMV (YYMMDD). |
| `emv/OnlineDataValidator.kt` | Valida o DE 55 antes de ir ao host: tags obrigatórias, tags proibidas (PAN, trilha), tamanhos fixos, ARQC, valor e moeda iguais ao pedido. Erros não carregam valor. |
| `emv/ProcessingRestrictions.kt` | Restrições de processamento do cartão (§10.4): versão da aplicação, Application Usage Control (Table 36), vigência. Cada falha liga um bit da TVR. |
| `emv/Registers.kt` | Registradores de bits: `ByteMask`, `Tvr` (5 bytes, Annex C5), `Tsi` (2 bytes, Annex C6) e `ActionCode` (códigos de ação TAC/IAC). |
| `emv/Tags.kt` | Constantes das tags EMV usadas pelo SDK (Annex A), além das listas de tags obrigatórias e proibidas no DE 55. |
| `emv/TerminalActionAnalysis.kt` | Análise de ação do terminal (§10.7): decide TC, ARQC ou AAC pela TVR, IAC e TAC (Denial, Online, Default). |
| `emv/TerminalRiskManagement.kt` | Gerenciamento de risco do terminal (§10.6): floor limit, seleção aleatória e checagem de velocidade. Cada função devolve o efeito na TVR. |
| `emv/Tlv.kt` | BER-TLV estrito (Annex B): decodifica e codifica tags de 1 a 3 bytes, com limite de profundidade. |
| `kernel/KernelDatasource.kt` | Datasource do kernel EMV do fabricante: `loadTables`, `start` (até o primeiro GENERATE AC) e `complete` (segundo GENERATE AC, com a resposta do host). Simulação: `FakeKernel`. |
| `kernel/KernelEntities.kt` | Tipos que cruzam a fronteira do kernel: `KernelStartRequest`, `KernelStart` (Online com o cartão ou Finished), `CardSnapshot`, `HostEmvResult`, `KernelOutcome`, `KernelCallbacks`, `CardApplication`, `TerminalEvent` e `MessageCode`. |
| `kernel/KernelModels.kt` | DTOs do kernel: `KernelAid` (AID com TACs e floor limit) e `KernelCapk` (chave pública com checksum). |
| `security/SecureLogger.kt` | Logger seguro: só grava campos da lista branca (`LogFields`). `Luhn` e `PanDetector` reconhecem PAN em texto; `PanMasker` mascara como 6 primeiros e 4 últimos. `LogRecord` é o registro já filtrado. |
| `system/SystemClockDatasource.kt` | Implementação real do sistema: relógio do dispositivo, UUID v4 e aleatoriedade do JVM. `onLog` recebe os registros. |
| `system/SystemDatasource.kt` | Datasource do sistema: relógio (`nowMillis`, `today`), ids de transação, aleatoriedade e `log`. |

Este arquivo é gerado a partir do código e deve ser atualizado junto com ele.
