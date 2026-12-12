package com.amamiyakokoro.box.service

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ProfileDirectoryUpdateTest {
    @get:Rule val folder = TemporaryFolder()
    private val id = UUID.randomUUID().toString()
    private val target: File get() = folder.root.resolve(id)

    private fun prepare(update: ProfileDirectoryUpdate) {
        target.mkdirs()
        target.resolve("config.yaml").writeText("previous")
        target.resolve("providers").mkdir()
        target.resolve("providers/one").writeText("previous provider")
        update.prepare()
        update.staging.resolve("config.yaml").writeText("validated")
        update.staging.resolve("providers/one").writeText("new provider")
    }

    @Test fun rollbackOnFailedStagingRenameOrMetadataWrite() {
        for (failureStep in 1..3) {
            var step = 0
            val update = ProfileDirectoryUpdate(target) { from, to ->
                if (++step == failureStep && failureStep <= 2) throw IOException("injected rename failure")
                Files.move(from.toPath(), to.toPath(), StandardCopyOption.ATOMIC_MOVE)
            }
            prepare(update)
            assertThrows(IOException::class.java) {
                update.commit { throw IOException("injected metadata failure") }
            }
            assertEquals("previous", target.resolve("config.yaml").readText())
            assertEquals("previous provider", target.resolve("providers/one").readText())
        }
    }

    @Test fun startupRestoresMissingDirectoryAndKeepsCompletedSwap() {
        val update = ProfileDirectoryUpdate(target)
        prepare(update)
        val backup = folder.root.resolve(".$id.previous")
        assertTrue(target.renameTo(backup))
        recoverProfileUpdates(folder.root)
        assertEquals("previous", target.resolve("config.yaml").readText())
        assertFalse(update.staging.exists())

        prepare(update)
        assertTrue(target.renameTo(backup))
        assertTrue(update.staging.renameTo(target))
        recoverProfileUpdates(folder.root)
        assertEquals("validated", target.resolve("config.yaml").readText())
        assertEquals("new provider", target.resolve("providers/one").readText())
        assertFalse(backup.exists())
    }

    @Test fun startupRestoresPreviousTreeIfReaderAlreadyCreatedDirectory() {
        val update = ProfileDirectoryUpdate(target)
        prepare(update)
        assertTrue(target.renameTo(folder.root.resolve(".$id.previous")))
        assertTrue(target.mkdir())
        recoverProfileUpdates(folder.root)
        assertEquals("previous", target.resolve("config.yaml").readText())
        assertEquals("previous provider", target.resolve("providers/one").readText())
        assertFalse(update.staging.exists())
    }

    @Test fun startupDiscardsOnlyAbandonedStagingForProfiles() {
        val update = ProfileDirectoryUpdate(target)
        prepare(update)
        val unrelated = folder.root.resolve(".other.pending")
        assertTrue(unrelated.mkdir())
        recoverProfileUpdates(folder.root)
        assertFalse(update.staging.exists())
        assertTrue(unrelated.exists())
        assertEquals("previous", target.resolve("config.yaml").readText())
    }

    @Test fun successfulCommitPublishesValidatedTreeAndCleansBackup() {
        val update = ProfileDirectoryUpdate(target)
        prepare(update)
        var metadataSaved = false
        update.commit {
            assertEquals("validated", target.resolve("config.yaml").readText())
            metadataSaved = true
        }
        assertTrue(metadataSaved)
        assertEquals(listOf(id), folder.root.list()!!.toList())
    }
}
