package com.amamiyakokoro.box.core

import com.amamiyakokoro.box.core.domain.ConnectionHistoryManager
import com.amamiyakokoro.box.core.model.ConnectionInfo
import com.amamiyakokoro.box.core.model.ConnectionSnapshot
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectionHistoryManagerTest {
    private val history = ConnectionHistoryManager
    private val connection = ConnectionInfo(id = "brief", download = 123)

    @After
    fun reset() = history.clear()

    @Test
    fun briefConnectionFromScreenSnapshotsIsRememberedOnce() = runBlocking {
        history.observe { ConnectionSnapshot(connections = listOf(connection)) }
        history.observe { ConnectionSnapshot() }
        history.observe { ConnectionSnapshot() }
        assertEquals(listOf(connection), history.closedConnections.value)
    }

    @Test
    fun lateStatisticsSampleDoesNotCloseANewerConnection() = runBlocking {
        history.observe {
            history.observe { ConnectionSnapshot(connections = listOf(connection)) }
            ConnectionSnapshot()
        }
        assertTrue(history.closedConnections.value.isEmpty())
        history.endSession()
        assertEquals(listOf(connection), history.closedConnections.value)
    }

    @Test
    fun manualCloseRetainsLatestCountersEvenIfRefreshFails() = runBlocking {
        history.observe { ConnectionSnapshot(connections = listOf(connection)) }
        history.recordClosed(connection.copy(download = 1))
        assertEquals(listOf(connection), history.closedConnections.value)
        history.observe { ConnectionSnapshot() }
        assertEquals(1, history.closedConnections.value.size)
    }
}
