package com.amamiyakokoro.box.data.controller

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test

class BackupRestorePlanTest {
    @Test fun invalidLaterSectionsFailBeforeApplyingAppSettings() {
        for (invalid in listOf(
            """"network":42""",
            """"profileLinks":{"links":null}""",
            """"profileLinks":{"links":[{"name":"missing id and URL"}]}""",
            """"overrideConfigs":{"configs":[{"id":"missing fields"}]}""",
        )) {
            val stores = Json.parseToJsonElement("""{"app":{"hideAppIcon":true},$invalid}""").jsonObject
            assertThrows(RuntimeException::class.java) { decodeBackupStores(stores, Json) }
        }
    }

    @Test fun acceptsOlderPartialBackups() {
        val stores = Json.parseToJsonElement("""{"app":{"hideAppIcon":true}}""").jsonObject
        val decoded = decodeBackupStores(stores, Json)
        assertEquals(stores.getValue("app"), decoded.app)
        assertTrue(decoded.overrideConfigs.isEmpty())
        assertNull(decoded.network)
    }

    @Test fun rollsBackTheFailingWriteAsWellAsCompletedChanges() {
        for (failDuringPreferences in listOf(true, false)) {
            val plan = BackupRestorePlan()
            var app = "before"
            var network = false
            plan.change(app, "after") { app = it }
            plan.change(network, true) {
                network = it
                if (it && failDuringPreferences) error("preference failed")
            }
            assertEquals("before", app)
            assertThrows(IllegalStateException::class.java) { plan.commit { error("file failed") } }
            assertEquals("before", app)
            assertFalse(network)
        }
    }

    @Test fun commitsAllValidatedChanges() {
        val plan = BackupRestorePlan()
        var app = false
        var files = false
        plan.change(app, true) { app = it }
        plan.commit { files = true }
        assertTrue(app && files)
    }
}
