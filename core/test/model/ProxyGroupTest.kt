package com.amamiyakokoro.box.core.model

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class ProxyGroupTest {
    @Test
    fun decodesNaiveNodeInSelectorGroup() {
        val group = Json.decodeFromString<ProxyGroup>(
            """{
                "name": "GLOBAL",
                "type": "Selector",
                "now": "node",
                "proxies": [
                    {"name":"node","title":"node","subtitle":"Naive","type":"Naive","delay":42}
                ]
            }""",
        )

        val node = group.proxies.single()
        assertEquals(Proxy.Type.Naive, node.type)
        assertFalse(node.type.group)
    }
}
