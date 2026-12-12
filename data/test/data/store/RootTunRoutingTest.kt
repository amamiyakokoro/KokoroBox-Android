package com.amamiyakokoro.box.data.store

import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.*
import org.junit.Test

class RootTunRoutingTest {
    @Test fun settingsAndRestoresKeepRedirectDependentOnRoutes() {
        val flags = listOf(false, true)
        for (initialRoute in flags) for (initialRedirect in flags) {
            for (targetRoute in flags) for (targetRedirect in flags) {
                val route = MutableStateFlow(initialRoute)
                val redirect = MutableStateFlow(initialRedirect)
                var writes = 0
                fun preference(flow: MutableStateFlow<Boolean>) = Preference(
                    state = flow,
                    update = {
                        flow.value = it
                        writes++
                        assertTrue(route.value || !redirect.value)
                    },
                    get = { flow.value },
                )
                val changed = setRootTunRoutingPreferences(
                    preference(route), preference(redirect), targetRoute, targetRedirect,
                )
                assertEquals(targetRoute, route.value)
                assertEquals(targetRoute && targetRedirect, redirect.value)
                assertEquals(initialRoute != route.value || initialRedirect != redirect.value, changed)
                assertEquals(writes > 0, changed)
            }
        }
    }
}
