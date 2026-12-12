package com.amamiyakokoro.box.data.store

import com.amamiyakokoro.box.core.model.ConfigurationOverride
import com.amamiyakokoro.box.data.model.OverrideConfig
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class OverrideImportBatchTest {
    @Test fun partialFailureRecordsOnlyCommittedEntriesAndRetryResumesAtFailure() = runBlocking {
        val configs = listOf("a", "b", "c").map {
            OverrideConfig(it, it, config = ConfigurationOverride(), isSystem = false, createdAt = 1L, updatedAt = 1L)
        }
        val batch = OverrideImportBatch(configs)
        val attempts = mutableListOf<String>()
        try {
            batch.saveRemaining {
                attempts.add(it.id)
                if (it.id == "b") throw IOException("write failed")
            }
            fail("Expected the second write to fail")
        } catch (_: IOException) {
            assertEquals(1, batch.saved)
            assertEquals(3, batch.total)
            assertEquals("a", batch.lastSavedId)
        }
        batch.saveRemaining { attempts.add(it.id) }
        assertEquals(listOf("a", "b", "b", "c"), attempts)
        assertEquals(3, batch.saved)
        assertEquals("c", batch.lastSavedId)
    }
}
