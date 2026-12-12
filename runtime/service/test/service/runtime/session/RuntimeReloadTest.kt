package com.amamiyakokoro.box.service.runtime.session

import com.amamiyakokoro.box.data.model.ProxyMode
import com.amamiyakokoro.box.service.runtime.state.RuntimeOwner
import com.amamiyakokoro.box.service.runtime.state.RuntimePhase
import com.amamiyakokoro.box.service.runtime.state.RuntimeSnapshot
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class RuntimeReloadTest {
    @get:Rule val directory = TemporaryFolder()
    private val previous = RuntimeSnapshot(
        owner = RuntimeOwner.RootTun, phase = RuntimePhase.Running, targetMode = ProxyMode.RootTun,
        profileUuid = "old", transportReady = true, effectiveFingerprint = "old rules",
    )

    private fun spec(target: File) = RuntimeSpec(
        RuntimeOwner.RootTun, "new", "New", target.parent, runtimeConfigPath = target.path,
    )

    @Test fun invalidCandidateKeepsThePreviousProfileAndYaml() {
        val target = directory.newFile("runtime.yaml").apply { writeText("old rules") }
        val reload = RuntimeReload(previous)
        assertThrows(IllegalArgumentException::class.java) {
            reload.load(spec(target)) {
                File(it.runtimeConfigPath).writeText("rejected rules")
                throw IllegalArgumentException("invalid override")
            }
        }
        assertEquals("old rules", target.readText())
        assertEquals(listOf(target), directory.root.listFiles()!!.toList())
        assertEquals(previous.copy(lastError = "invalid override"), reload.recoverableSnapshot("invalid override"))
    }

    @Test fun afterNativeApplyAReadinessErrorCannotRestoreTheOldStatus() {
        val target = directory.newFile("runtime.yaml")
        val reload = RuntimeReload(previous)
        reload.load(spec(target)) { File(it.runtimeConfigPath).writeText("new rules") }
        assertEquals("new rules", target.readText())
        assertNull(reload.recoverableSnapshot("no groups"))
    }

    @Test fun failurePublishingTheAcceptedFileIsAlsoPostApply() {
        val target = directory.newFolder("runtime.yaml")
        val reload = RuntimeReload(previous)
        assertThrows(IllegalStateException::class.java) {
            reload.load(spec(target)) { File(it.runtimeConfigPath).writeText("new rules") }
        }
        assertNull(reload.recoverableSnapshot("publish failed"))
    }
}
