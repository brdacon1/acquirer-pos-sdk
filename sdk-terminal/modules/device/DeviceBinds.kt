package com.acquirer.terminal.device

import com.acquirer.terminal.contract.device.DeviceDatasource
import com.acquirer.terminal.device.data.repository.DeviceRepositoryImpl
import com.acquirer.terminal.device.domain.repository.DeviceRepository

/** Módulo 2: leitor de cartão e integridade do terminal. Injete [FakeDevice] na simulação. */
class DeviceBinds(datasource: DeviceDatasource) {
    val repository: DeviceRepository = DeviceRepositoryImpl(datasource)
}
