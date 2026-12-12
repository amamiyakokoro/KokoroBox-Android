package com.amamiyakokoro.box.service

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import timber.log.Timber

/** Stage and swap directories on the same filesystem. Only a validated tree is ever installed. */
internal class ProfileDirectoryUpdate(
    private val target: File,
    private val move: (File, File) -> Unit = { from, to ->
        Files.move(from.toPath(), to.toPath(), StandardCopyOption.ATOMIC_MOVE)
    },
) {
    private val root = requireNotNull(target.parentFile)
    val staging = root.resolve(".${target.name}.pending")
    private val backup = root.resolve(".${target.name}.previous")

    fun prepare() {
        recover()
        if (!staging.mkdirs()) {
            throw IOException("Could not prepare the profile staging directory")
        }
        try {
            if (target.exists()) target.copyRecursively(staging, overwrite = true)
        } catch (failure: Exception) {
            staging.deleteRecursively()
            throw failure
        }
    }

    fun commit(saveMetadata: () -> Unit) {
        check(staging.resolve("config.yaml").isFile) { "Missing staged profile" }
        if (target.exists()) move(target, backup)
        try {
            move(staging, target)
            saveMetadata()
        } catch (failure: Exception) {
            try {
                if (target.exists()) move(target, staging)
                if (backup.exists()) move(backup, target)
            } catch (rollback: Exception) {
                // Leave the previous copy for recovery on the next launch.
                failure.addSuppressed(rollback)
            }
            throw failure
        }
        backup.deleteRecursively()
    }

    fun recover() {
        if (backup.exists()) {
            if (target.resolve("config.yaml").isFile) {
                // The second rename completed, so the validated tree is already in place.
                check(backup.deleteRecursively()) { "Could not remove previous profile" }
            } else {
                if (target.exists()) {
                    // A profile reader may have recreated the directory before recovery.
                    check(backup.resolve("config.yaml").isFile) { "Incomplete previous profile" }
                    check(staging.deleteRecursively()) { "Could not clear pending profile" }
                    move(target, staging)
                }
                move(backup, target)
            }
        }
        check(staging.deleteRecursively()) { "Could not clear pending profile" }
    }

    fun discardBackup() {
        check(backup.deleteRecursively()) { "Could not discard previous profile" }
    }
}

/** Called before the app starts any profile readers or background updates. */
fun recoverProfileUpdates(importedDir: File) {
    importedDir.listFiles()?.filter { it.name.startsWith('.') && it.extension in setOf("previous", "pending") }
        ?.map { it.nameWithoutExtension.removePrefix(".") }?.distinct()
        ?.forEach { id ->
            if (runCatching { UUID.fromString(id) }.getOrNull()?.toString() != id) return@forEach
            runCatching { ProfileDirectoryUpdate(importedDir.resolve(id)).recover() }
                .onFailure { Timber.e(it, "Could not restore profile %s", id) }
        }
}
