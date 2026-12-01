package com.acquirer.pos.modules.payment.terminal.data.model

import com.acquirer.terminal.contract.kernel.KernelAid
import com.acquirer.terminal.contract.kernel.KernelCapk
import com.acquirer.terminal.device.domain.repository.CardRepository
import com.acquirer.pos.modules.payment.terminal.domain.entity.EmvTables
import com.acquirer.terminal.contract.emv.EmvDate

/** Traduz as tabelas do terminal para o formato do kernel. Quem conhece os dois formatos é o terminal. */
fun EmvTables.toKernelAids(terminalCountryCode: String): List<KernelAid> = aids.map {
    KernelAid(it.aid, it.tacDenial, it.tacOnline, it.tacDefault, it.floorLimit, terminalCountryCode)
}

fun EmvTables.toKernelCapks(): List<KernelCapk> = capks.map {
    KernelCapk(it.rid, it.index, it.modulus, it.exponent, EmvDate.format(it.expiration), it.checksum)
}

/** Carrega as tabelas no kernel. Lista vazia quando não há tabelas. Devolve avisos do kernel. */
suspend fun CardRepository.loadEmvTables(tables: EmvTables?, terminalCountryCode: String): List<String> {
    if (tables == null) return emptyList()
    return loadTables(tables.toKernelAids(terminalCountryCode), tables.toKernelCapks())
}
