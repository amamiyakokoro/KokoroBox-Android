package com.amamiyakokoro.box.data.store

import com.amamiyakokoro.box.core.model.ConfigurationOverride
import com.amamiyakokoro.box.data.model.MetadataIndex
import com.amamiyakokoro.box.data.model.OverrideConfig
import com.amamiyakokoro.box.data.model.ProfileBinding
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class OverridePersistenceTest {
    @get:Rule val folder = TemporaryFolder()
    private val root: File get() = folder.root

    private fun config(id: String) = OverrideConfig(
        id, id, config = ConfigurationOverride(httpPort = 8080), isSystem = false,
        createdAt = 1L, updatedAt = 1L,
    )

    @Test fun deletingSharedOverrideDetachesEveryProfileAndPreservesOrderAndPreset() = runBlocking {
        val store = OverrideConfigStore(root)
        val bindings = ProfileBindingStore(store)
        for (id in listOf("a", "b", "c")) store.save(config(id))
        bindings.setBinding(ProfileBinding("one", listOf("c", "a", "b"), enabled = true))
        bindings.setBinding(ProfileBinding("two", listOf("b", "a", "c")))
        assertTrue(store.delete("a"))
        val expected = mapOf(
            "one" to ProfileBinding("one", listOf("c", "b"), enabled = true),
            "two" to ProfileBinding("two", listOf("b", "c")),
        )
        assertEquals(expected, bindings.getAllBindingsFlow().first().associateBy { it.profileId })
        assertEquals(expected, OverrideMetadataStore(root).readForRuntime().profileChains)
        assertFalse(store.getConfigFilePath("a").exists())
    }

    @Test fun legacyBindingsRepairMissingIdsAndDropDanglingReferences() {
        val file = root.resolve("overrides/metadata.json")
        file.parentFile!!.mkdirs()
        val legacy = """{
          "configs":{"keep":{"id":"keep","name":"Keep","createdAt":1,"updatedAt":2}},
          "profileChains":{
            "one":{"enableSystemPreset":true,"overrideIds":["preset-default","missing","keep"]},
            "two":{"enabled":false,"overrideIds":["__custom_routing__","keep"]}
          }
        }"""
        file.writeText(legacy)
        val store = OverrideMetadataStore(root)
        val readOnly = store.readForRuntime()
        assertEquals(legacy, file.readText())
        assertEquals(ProfileBinding("one", listOf("keep"), enabled = true), readOnly.profileChains["one"])
        assertEquals(ProfileBinding("two", listOf("keep")), readOnly.profileChains["two"])
        assertEquals(readOnly, store.read())
        assertEquals(legacy, root.resolve("overrides/metadata.json.bak").readText())
        assertEquals(readOnly, Json.decodeFromString(MetadataIndex.serializer(), file.readText()))
        assertEquals(readOnly, OverrideMetadataStore(root).readForRuntime())
    }

    @Test fun corruptMetadataCannotBeOverwrittenWithAnEmptyIndex() {
        val file = root.resolve("overrides/metadata.json")
        file.parentFile!!.mkdirs()
        file.writeText("{")
        assertThrows(IllegalArgumentException::class.java) {
            OverrideMetadataStore(root).update { it.upsertProfileChain(ProfileBinding("two")) }
        }
        assertEquals("{", file.readText())
    }

    @Test fun invalidEditsLeaveOriginalConfigReadable() = runBlocking {
        val store = OverrideConfigStore(root)
        store.save(config("a"))
        val original = store.getConfigJsonContent("a")
        for (invalid in listOf("{", """{"port":"bad"}""", "[]")) {
            assertFalse(store.saveConfigJsonContent("a", invalid))
            assertEquals(original, store.getConfigJsonContent("a"))
            assertEquals(8080, store.getUserConfigs().single().config.httpPort)
        }
        assertTrue(store.saveConfigJsonContent("a", """{"port":2020}"""))
        assertEquals(2020, store.getUserConfigs().single().config.httpPort)
        assertEquals(listOf("a.json"), store.getConfigsDirectory().list()!!.toList())
    }
}
