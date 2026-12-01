package com.acquirer.pos.modules.payment.transaction.data.datasource

import com.acquirer.pos.modules.payment.transaction.data.datasource.OutboxDatasource

import com.acquirer.pos.modules.payment.transaction.domain.entity.OutboxItem
import com.acquirer.pos.modules.payment.transaction.domain.entity.OutboxKind
import java.util.concurrent.ConcurrentHashMap

/** Simulação em memória da outbox. */
class InMemoryOutboxDatasource : OutboxDatasource {
    private val items = ConcurrentHashMap<String, OutboxItem>()
    private val dead = ConcurrentHashMap<String, Pair<OutboxItem, String>>()

    /** Upsert pela chave: se já existe, mantém o item atual (idempotente). */
    override suspend fun enqueue(item: OutboxItem) {
        items.putIfAbsent(item.key, item)
    }
    override suspend fun due(nowMillis: Long, limit: Int): List<OutboxItem> =
        items.values
            .filter { it.nextAttemptAtMillis <= nowMillis }
            .sortedWith(compareBy<OutboxItem> { if (it.kind == OutboxKind.REVERSAL) 0 else 1 }.thenBy { it.createdAtMillis })
            .take(limit)
    override suspend fun update(item: OutboxItem) {
        items[item.key] = item
    }
    override suspend fun remove(key: String) {
        items.remove(key)
    }
    override suspend fun deadLetter(item: OutboxItem, reason: String) {
        items.remove(item.key)
        dead[item.key] = item to reason
    }
    override suspend fun pending(): List<OutboxItem> = items.values.sortedBy { it.createdAtMillis }
    override suspend fun deadLetters(): List<Pair<OutboxItem, String>> = dead.values.toList()
}
