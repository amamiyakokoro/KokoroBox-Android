package com.amamiyakokoro.box.feature.meta.presentation.viewmodel

import com.amamiyakokoro.box.core.model.ConnectionInfo
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Test

class ConnectionSortingTest {
    @Test
    fun closedConnectionsUseSelectedSortAfterFiltering() {
        val alpha = ConnectionInfo(id = "a", start = "10", upload = 20, download = 10,
            metadata = buildJsonObject { put("host", "alpha.example") })
        val beta = ConnectionInfo(id = "b", start = "11", upload = 10, download = 20,
            metadata = buildJsonObject { put("host", "beta.example") })
        val closed = listOf(beta, ConnectionInfo(id = "other"), alpha)
        fun sortedBy(sort: ConnectionSort) = buildFilteredConnections(
            ConnectionState(selectedTab = ConnectionTab.CLOSED, sortBy = sort, searchQuery = ".example"),
            closed,
        )
        assertEquals(listOf(alpha, beta), sortedBy(ConnectionSort.Host))
        assertEquals(listOf(alpha, beta), sortedBy(ConnectionSort.Upload))
        assertEquals(listOf(beta, alpha), sortedBy(ConnectionSort.Time))
        assertEquals(listOf(beta, alpha), sortedBy(ConnectionSort.Download))
    }
}
