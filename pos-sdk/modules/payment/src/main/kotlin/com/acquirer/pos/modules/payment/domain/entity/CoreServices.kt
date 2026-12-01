package com.acquirer.terminal.system.domain.entity

import com.acquirer.terminal.contract.system.SystemDatasource
import com.acquirer.terminal.contract.security.SecureLogger

/** Serviços transversais usados por todos os usecases: relógio, ids, log e versão do SDK. */
data class CoreServices(
    val clock: SystemDatasource,
    val ids: SystemDatasource,
    val logger: SecureLogger,
    val sdkVersion: String,
)
