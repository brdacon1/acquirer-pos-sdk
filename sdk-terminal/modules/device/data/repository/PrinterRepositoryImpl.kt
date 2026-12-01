package com.acquirer.terminal.device.data.repository

import com.acquirer.terminal.contract.device.PrinterDatasource
import com.acquirer.terminal.contract.flatten
import com.acquirer.terminal.contract.guard
import com.acquirer.terminal.device.domain.repository.PrinterRepository

class PrinterRepositoryImpl(private val datasource: PrinterDatasource) : PrinterRepository {
    override suspend fun print(lines: List<String>) = guard { datasource.print(lines) }
    override suspend fun status() = guard { datasource.status() }
}
