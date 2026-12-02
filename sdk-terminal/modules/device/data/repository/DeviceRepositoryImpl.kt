
package com.acquirer.terminal.device.data.repository

import com.acquirer.terminal.device.domain.repository.DeviceRepository
import com.acquirer.terminal.contract.device.DeviceDatasource
import com.acquirer.terminal.contract.EntryMode
import com.acquirer.terminal.contract.flatten
import com.acquirer.terminal.contract.guard
import com.acquirer.terminal.contract.guardSync

class DeviceRepositoryImpl(private val datasource: DeviceDatasource) : DeviceRepository {
    override suspend fun waitCard(modes: Set<EntryMode>, timeoutMillis: Long) =
        guard { datasource.waitCard(modes, timeoutMillis) }.flatten()
    override suspend fun waitRemoval() = guard { datasource.waitRemoval() }
    override suspend fun readPin(attemptsLeft: Int?) = guard { datasource.readPin(attemptsLeft) }.flatten()
    override fun cancelWait() = datasource.cancelWait()
    override fun info() = guardSync { datasource.info() }
    override suspend fun checkIntegrity() = guard { datasource.integrity() }
}
