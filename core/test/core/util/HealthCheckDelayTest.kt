package com.amamiyakokoro.box.core.util

import org.junit.Assert.assertEquals
import org.junit.Test

class HealthCheckDelayTest {
    @Test fun readsDelayFromNativePayload() {
        assertEquals(123, decodeHealthCheckDelay("""{"delay":123,"extra":"field"}"""))
    }

    @Test fun timeoutsAndMalformedResultsAreFailures() {
        for (payload in listOf(
            """{"delay":-1}""", """{"delay":65535}""", """{"delay":0}""",
            """{"delay":null}""", """{"delay":{}}""", "{}", "123", "", "{",
        )) {
            assertEquals(payload, -1, decodeHealthCheckDelay(payload))
        }
    }
}
