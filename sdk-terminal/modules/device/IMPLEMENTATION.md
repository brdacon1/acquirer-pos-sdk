# device

Leitor de cartão, impressora e kernel EMV, como o terminal os oferece. Cada peça tem contrato (`domain/repository`), implementação do repositório (`data/repository`) e o `Binds` que a monta a partir do datasource do fabricante.

**Depende de:** `terminal-contract`.

## Arquivos

| Arquivo | O que faz |
|---|---|
| `DeviceBinds.kt` | Monta o leitor: recebe o `DeviceDatasource` e expõe o `DeviceRepository`. |
| `KernelBinds.kt` | Monta o kernel: recebe o `KernelDatasource` e o leitor, e expõe o `KernelRepository` e o `CardRepository` (fluxo de venda). |
| `PrinterBinds.kt` | Monta a impressora: recebe o `PrinterDatasource` e expõe o `PrinterRepository`. |
| `data/repository/CardRepositoryImpl.kt` | Cartão = leitor + kernel. Encaminha a espera do cartão e o fluxo de chip ao kernel. Não conhece tabelas do terminal. |
| `data/repository/DeviceRepositoryImpl.kt` | Implementa `DeviceRepository` sobre o datasource, envolvendo cada chamada com `guard`. |
| `data/repository/KernelRepositoryImpl.kt` | Implementa `KernelRepository` sobre o datasource, envolvendo cada chamada com `guard`. |
| `data/repository/PrinterRepositoryImpl.kt` | Implementa `PrinterRepository` sobre o datasource, envolvendo cada chamada com `guard`. |
| `domain/repository/CardRepository.kt` | Contrato do cartão para os usecases: espera o cartão, carrega tabelas, inicia e completa o chip. É a única porta de acesso ao chip. |
| `domain/repository/DeviceRepository.kt` | Contrato do leitor: `waitCard`, `waitRemoval`, `cancelWait`, `info` e `checkIntegrity`. Toda chamada devolve `Outcome`. |
| `domain/repository/KernelRepository.kt` | Contrato do kernel EMV: `loadTables`, `start` e `complete`. |
| `domain/repository/PrinterRepository.kt` | Contrato da impressora: `print(lines)` e `status()`. |
| `domain/entity/IntegrityVerdict.kt` | Veredito de integridade do terminal (Trusted ou Compromised). |
| `domain/entity/KernelEntities.kt` | Entidades do kernel usadas pelo domínio (ver `terminal-contract/kernel`). |
| `data/model/KernelModels.kt` | DTOs de AID e de CAPK entregues ao kernel. |
| `data/datasource/ (vazio)` | Os datasources ficam no `terminal-contract`; a implementação real vem do fabricante e a simulada em `hardware-simulator`. |

Este arquivo é gerado a partir do código e deve ser atualizado junto com ele.
