/*
 * This file is part of KokoroBox.
 *
 * KokoroBox is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 *
 * Copyright (c)  AmamiyaKokoro 2025 - Present
 *
 */



package com.amamiyakokoro.box.core.domain

import com.amamiyakokoro.box.core.model.ConnectionInfo
import com.amamiyakokoro.box.core.model.ConnectionSnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

object ConnectionHistoryManager {
    private const val MAX_SIZE = 100

    private val _closedConnections = MutableStateFlow<List<ConnectionInfo>>(emptyList())
    val closedConnections = _closedConnections.asStateFlow()
    private var previousConnections = mutableMapOf<String, ConnectionInfo>()
    private val lock = Any()
    private var issued = 0L
    private var applied = 0L

    /** The screen and statistics collector can finish their snapshot queries out of order. */
    suspend fun observe(query: suspend () -> ConnectionSnapshot): ConnectionSnapshot {
        val sequence = synchronized(lock) { ++issued }
        val snapshot = query()
        synchronized(lock) {
            if (sequence > applied) {
                applied = sequence
                val current = snapshot.connections.associateByTo(mutableMapOf()) { it.id }
                rememberClosed(previousConnections.values.filter { it.id !in current })
                previousConnections = current
            }
        }
        return snapshot
    }

    fun recordClosed(connection: ConnectionInfo) = synchronized(lock) {
        // Discard older in-flight snapshots that can still include this connection.
        applied = ++issued
        rememberClosed(listOf(previousConnections.remove(connection.id) ?: connection))
    }

    fun endSession() = synchronized(lock) {
        applied = ++issued
        rememberClosed(previousConnections.values)
        previousConnections.clear()
    }

    private fun rememberClosed(connections: Collection<ConnectionInfo>) {
        if (connections.isEmpty()) return
        val previous = _closedConnections.value
        val knownIds = previous.mapTo(hashSetOf()) { it.id }
        val newlyClosed = connections.filter { knownIds.add(it.id) }
        if (newlyClosed.isNotEmpty()) {
            _closedConnections.value = (newlyClosed.asReversed() + previous).take(MAX_SIZE)
        }
    }

    fun clear() = synchronized(lock) {
        applied = ++issued
        _closedConnections.value = emptyList()
        previousConnections.clear()
    }
}
