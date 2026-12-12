package com.amamiyakokoro.box.data.store

import com.amamiyakokoro.box.data.model.OverrideConfig
import com.amamiyakokoro.box.data.model.OverrideMetadata

/** Keep generated IDs and advance only after the store acknowledges each entry. */
class OverrideImportBatch(private val entries: List<OverrideConfig>) {
    init {
        require(entries.isNotEmpty())
        require(entries.all { config ->
            config.id.matches(Regex("[A-Za-z0-9_-]+")) && !config.id.startsWith("__") &&
                !config.id.startsWith(OverrideMetadata.SYSTEM_PREFIX) && !config.isSystem
        }) { "Invalid override config ID" }
    }

    val total: Int get() = entries.size
    var saved: Int = 0
        private set
    val lastSavedId: String? get() = entries.getOrNull(saved - 1)?.id

    suspend fun saveRemaining(save: suspend (OverrideConfig) -> Unit) {
        while (saved < total) {
            save(entries[saved])
            saved++
        }
    }
}
