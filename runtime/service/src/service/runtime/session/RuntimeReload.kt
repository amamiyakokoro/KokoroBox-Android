package com.amamiyakokoro.box.service.runtime.session

import com.amamiyakokoro.box.service.runtime.state.RuntimeSnapshot
import java.io.File

/** Keep both the last good runtime YAML and the reported profile until Mihomo accepts the candidate. */
internal class RuntimeReload(private val previous: RuntimeSnapshot) {
    private var applied = false

    fun load(spec: RuntimeSpec, compileAndLoad: (RuntimeSpec) -> Unit) {
        val target = File(spec.runtimeConfigPath)
        val candidate = File.createTempFile("runtime-", ".yaml", target.parentFile)
        try {
            compileAndLoad(spec.copy(runtimeConfigPath = candidate.absolutePath))
            // Go's LoadCompiled returns an error only before hub.ApplyConfig. From this point
            // even a file promotion or readiness failure must tear down the changed core.
            applied = true
            check(candidate.renameTo(target)) { "Could not publish the reloaded runtime configuration" }
        } finally {
            candidate.delete()
        }
    }

    fun recoverableSnapshot(reason: String): RuntimeSnapshot? =
        if (applied) null else previous.copy(lastError = reason)
}
