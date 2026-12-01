package com.acquirer.terminal.device

import com.acquirer.terminal.device.DeviceBinds
import com.acquirer.terminal.contract.kernel.KernelDatasource
import com.acquirer.terminal.device.data.repository.CardRepositoryImpl
import com.acquirer.terminal.device.data.repository.KernelRepositoryImpl
import com.acquirer.terminal.device.domain.repository.CardRepository
import com.acquirer.terminal.device.domain.repository.KernelRepository

/** Módulo 3: kernel EMV. [cards] junta leitor e kernel para o fluxo de venda. */
class KernelBinds(datasource: KernelDatasource, device: DeviceBinds) {
    val repository: KernelRepository = KernelRepositoryImpl(datasource)
    val cards: CardRepository = CardRepositoryImpl(device.repository, repository)
}
