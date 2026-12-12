package com.amamiyakokoro.box.data.controller

import com.amamiyakokoro.box.data.store.Preference

/** Decoding builds a list of changes without mutating live preferences. */
internal class BackupRestorePlan {
    private data class Change(val apply: () -> Unit, val undo: () -> Unit)
    private val changes = mutableListOf<Change>()

    fun <T : Any> set(preference: Preference<T>, value: T?) {
        if (value == null) return
        change(preference.value, value) {
            preference.set(it)
            check(preference.value == it) { "Unable to persist restored preference" }
        }
    }

    fun <T> change(old: T, new: T, write: (T) -> Unit) {
        if (old != new) changes += Change({ write(new) }, { write(old) })
    }

    fun commit(commitFiles: () -> Unit) {
        var attempted = 0
        try {
            for (change in changes) {
                attempted++
                change.apply()
            }
            commitFiles()
        } catch (failure: Throwable) {
            for (i in attempted - 1 downTo 0) {
                runCatching(changes[i].undo).onFailure(failure::addSuppressed)
            }
            throw failure
        }
    }
}
