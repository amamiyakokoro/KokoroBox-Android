package com.amamiyakokoro.box.data.store

import com.amamiyakokoro.box.data.model.MetadataIndex
import com.amamiyakokoro.box.data.model.OverrideMetadata
import com.amamiyakokoro.box.data.model.ProfileBinding
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/** Both the editor and runtime must be able to read every profile chain we persist. */
class OverrideMetadataStore(filesDir: File) {
    private val directory = filesDir.resolve("overrides")
    private val file = directory.resolve("metadata.json")
    internal val bindings = MutableStateFlow<Map<String, ProfileBinding>>(emptyMap())

    // The root runtime can read and normalize legacy bindings without creating root-owned files.
    fun readForRuntime(): MetadataIndex = synchronized(lock) { readLocked(migrate = false) }

    internal fun read(): MetadataIndex = synchronized(lock) { readLocked(migrate = true) }

    internal fun update(transform: (MetadataIndex) -> MetadataIndex): MetadataIndex = synchronized(lock) {
        val current = readLocked(migrate = true)
        val next = normalize(transform(current))
        if (next != current) {
            file.writeOverrideAtomically(json.encodeToString(MetadataIndex.serializer(), next))
            bindings.value = next.profileChains
        }
        next
    }

    private fun readLocked(migrate: Boolean): MetadataIndex {
        if (!file.exists()) {
            bindings.value = emptyMap()
            return MetadataIndex()
        }
        val raw = file.readText()
        // A broken index must never be converted to an empty one on the next save.
        val document = json.parseToJsonElement(raw).jsonObject
        val chains = document["profileChains"]?.jsonObject.orEmpty()
        val repaired = JsonObject(chains.mapValues { (profileId, value) ->
            val fields = value.jsonObject.toMutableMap()
            fields["profileId"] = JsonPrimitive(profileId)
            fields.remove("enableSystemPreset")?.let { fields.putIfAbsent("enabled", it) }
            JsonObject(fields)
        })
        val decoded = json.decodeFromJsonElement(
            MetadataIndex.serializer(),
            JsonObject(document + ("profileChains" to repaired)),
        )
        val index = normalize(decoded)
        if (migrate && (chains != repaired || index != decoded)) {
            val encoded = json.encodeToString(MetadataIndex.serializer(), index)
            check(json.decodeFromString(MetadataIndex.serializer(), encoded) == index)
            directory.resolve("metadata.json.bak").writeOverrideAtomically(raw)
            file.writeOverrideAtomically(encoded)
        }
        bindings.value = index.profileChains
        return index
    }

    private fun normalize(index: MetadataIndex): MetadataIndex = index.copy(
        profileChains = index.profileChains.mapValues { (profileId, binding) ->
            binding.copy(
                profileId = profileId,
                overrideIds = binding.overrideIds.filterNot { id ->
                    id.startsWith(OverrideMetadata.SYSTEM_PREFIX) || id == "__custom_routing__" ||
                        (id !in index.configs && !directory.resolve("configs/$id.json").isFile)
                },
            )
        },
    ).normalizeUserSortOrders()

    private companion object {
        val lock = Any()
        val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            prettyPrint = true
        }
    }
}

internal fun File.writeOverrideAtomically(content: String) {
    val parent = requireNotNull(parentFile)
    parent.mkdirs()
    val temp = File.createTempFile("override-", ".tmp", parent)
    try {
        temp.outputStream().use {
            it.write(content.toByteArray())
            it.fd.sync()
        }
        Files.move(temp.toPath(), toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    } finally {
        temp.delete()
    }
}
