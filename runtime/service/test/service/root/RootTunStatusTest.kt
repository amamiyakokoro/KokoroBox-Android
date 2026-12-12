package com.amamiyakokoro.box.service.root

import com.amamiyakokoro.box.data.model.ProxyMode
import com.amamiyakokoro.box.service.runtime.session.RuntimeSpec
import com.amamiyakokoro.box.service.runtime.state.RuntimeOwner
import com.amamiyakokoro.box.service.runtime.state.RuntimePhase
import com.amamiyakokoro.box.service.runtime.state.RuntimeSnapshot
import org.junit.Assert.*
import org.junit.Test

class RootTunStatusTest {
    @Test fun newDaemonReportsIdleWhileReattachingToLiveDaemonPreservesItsProfile() {
        val idle = RuntimeSnapshot(targetMode = ProxyMode.RootTun)
        val cold = idle.toRootTunStatus(null)
        assertEquals(RootTunState.Idle, cold.state)
        assertFalse(cold.running)
        assertFalse(cold.runtimeReady)
        assertNull(cold.profileUuid)

        val live = idle.copy(
            phase = RuntimePhase.Running, owner = RuntimeOwner.RootTun,
            profileUuid = "current", effectiveFingerprint = "current rules",
        )
        val spec = RuntimeSpec(RuntimeOwner.RootTun, "current", "Active", "/profile", transportFingerprint = "tun")
        val attached = live.toRootTunStatus(spec)
        assertEquals(RootTunState.Running, attached.state)
        assertTrue(attached.runtimeReady)
        assertEquals("current", attached.profileUuid)
        assertEquals("current rules", attached.overrideFingerprint)
        assertEquals("tun", attached.transportFingerprint)
    }
}
