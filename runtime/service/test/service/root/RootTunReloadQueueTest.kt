package com.amamiyakokoro.box.service.root

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class RootTunReloadQueueTest {
    @Test fun onlyUpdatesToTheSelectedProfileInAnActiveSessionRequestAReload() {
        val selected = UUID.randomUUID()
        assertTrue(RootTunState.Running.shouldReloadUpdatedProfile(selected, selected))
        assertTrue(RootTunState.Starting.shouldReloadUpdatedProfile(selected, selected))
        assertFalse(RootTunState.Running.shouldReloadUpdatedProfile(null, selected))
        assertFalse(RootTunState.Running.shouldReloadUpdatedProfile(selected, UUID.randomUUID()))
        assertFalse(RootTunState.Idle.shouldReloadUpdatedProfile(selected, selected))
        assertFalse(RootTunState.Stopping.shouldReloadUpdatedProfile(selected, selected))
        assertFalse(RootTunState.Failed.shouldReloadUpdatedProfile(selected, selected))
    }

    @Test fun changesDuringReloadRunWithoutAThirdRequest() = runBlocking {
        val worker = Job()
        try {
            val queue = RootTunReloadQueue(CoroutineScope(coroutineContext + worker), debounceMillis = 5)
            val entered = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val finished = CompletableDeferred<Unit>()
            val events = mutableListOf<String>()
            withTimeout(3000L) {
                queue.enqueue {
                    entered.complete(Unit)
                    release.await()
                    events += "first"
                }
                entered.await()
                queue.enqueue {
                    events += "second"
                    finished.complete(Unit)
                }
                release.complete(Unit)
                finished.await()
            }
            assertEquals(listOf("first", "second"), events)
        } finally {
            worker.cancelAndJoin()
        }
    }
}
