package com.amamiyakokoro.box.service.root

import com.amamiyakokoro.box.service.runtime.config.AccessControlMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class RootTunPackageResolverTest {
    private val packages = mapOf("self" to 10000, "system" to 1000, "one" to 10001, "two" to 10002, "shared" to 10002)

    private fun included(vararg names: String, mode: AccessControlMode = AccessControlMode.AcceptSelected) =
        rootTunIncludedUids(mode, names.toSet(), packages, 10000) { "empty selection" }

    @Test fun rejectsEmptyMissingAndFilteredSelections() {
        assertThrows(IllegalStateException::class.java) { included() }
        assertThrows(IllegalStateException::class.java) { included("removed") }
        assertThrows(IllegalStateException::class.java) { included("system", "self") }
    }

    @Test fun partialSelectionIncludesOnlyValidDistinctAppUids() {
        assertEquals(listOf(10002), included("two", "missing", "shared", "self"))
        assertEquals(listOf(10001, 10002), included(mode = AccessControlMode.AcceptAll))
    }

    @Test fun rejectingEveryAppCannotTurnIntoAnUnrestrictedRoute() {
        assertEquals(listOf(10001), included("two", mode = AccessControlMode.RejectSelected))
        assertThrows(IllegalStateException::class.java) {
            included("one", "two", mode = AccessControlMode.RejectSelected)
        }
    }
}
