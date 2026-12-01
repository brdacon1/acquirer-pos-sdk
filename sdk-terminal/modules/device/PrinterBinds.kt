package com.acquirer.terminal.device

import com.acquirer.terminal.contract.device.PrinterDatasource
import com.acquirer.terminal.device.data.repository.PrinterRepositoryImpl
import com.acquirer.terminal.device.domain.repository.PrinterRepository

/** Monta a impressora a partir do datasource do fabricante (ou simulado). */
class PrinterBinds(datasource: PrinterDatasource) {
    val repository: PrinterRepository = PrinterRepositoryImpl(datasource)
}
