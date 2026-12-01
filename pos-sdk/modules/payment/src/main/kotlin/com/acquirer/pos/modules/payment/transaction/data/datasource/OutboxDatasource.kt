package com.acquirer.pos.modules.payment.transaction.data.datasource

import com.acquirer.pos.modules.payment.transaction.domain.entity.OutboxItem

/** Armazenamento local da outbox. Simulação: [InMemoryOutboxDatasource]. */
interface OutboxDatasource {
    suspend fun enqueue(item: OutboxItem)
    suspend fun due(nowMillis: Long, limit: Int): List<OutboxItem>
    suspend fun update(item: OutboxItem)
    suspend fun remove(key: String)
    suspend fun deadLetter(item: OutboxItem, reason: String)
    suspend fun pending(): List<OutboxItem>
    suspend fun deadLetters(): List<Pair<OutboxItem, String>>
}
