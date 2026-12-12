/*
 * This file is part of KokoroBox.
 *
 * KokoroBox is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 *
 * Copyright (c)  AmamiyaKokoro 2025 - Present
 *
 */

package com.amamiyakokoro.box.service.root

import android.content.Context
import com.amamiyakokoro.box.core.model.LogMessage
import com.amamiyakokoro.box.data.model.ProxyMode
import com.amamiyakokoro.box.service.StatusProvider
import com.amamiyakokoro.box.service.runtime.session.RuntimeHost
import com.amamiyakokoro.box.service.runtime.session.RuntimeSpec
import com.amamiyakokoro.box.service.runtime.state.RuntimePhase
import com.amamiyakokoro.box.service.runtime.state.RuntimeSnapshot
import com.amamiyakokoro.box.service.runtime.util.sendClashStarted
import com.amamiyakokoro.box.service.runtime.util.sendClashStopped
import com.amamiyakokoro.box.service.runtime.util.sendProfileLoaded
import java.util.UUID

internal class RootTunRuntimeHost(
    private val service: RootTunRootService,
    private val stateStore: RootTunStateStore,
) : RuntimeHost {

    override val context: Context = service
    override val mode: ProxyMode = ProxyMode.RootTun

    override fun onStarting(spec: RuntimeSpec) {
        StatusProvider.clearLegacyStateFiles()
        StatusProvider.markRuntimeStarting(ProxyMode.RootTun)
    }

    override fun onStarted(spec: RuntimeSpec) {
        StatusProvider.markRuntimeRunning(ProxyMode.RootTun)
        service.sendClashStarted()
    }

    override fun onStopped(reason: String?) {
        StatusProvider.markRuntimeIdle(ProxyMode.RootTun)
        service.sendClashStopped(reason)
    }

    override fun onProfileLoaded(profileUuid: String) {
        service.sendProfileLoaded(UUID.fromString(profileUuid))
    }

    override fun onSnapshotChanged(snapshot: RuntimeSnapshot) {
        stateStore.updateStatus(snapshot.toRootTunStatus(service.runtimeSpec))
        service.publishStatusChanged()
    }

    override fun onLogReady(ready: Boolean) = Unit

    override fun onLogItem(log: LogMessage) = Unit

    override fun reportFailure(error: String) {
        StatusProvider.markRuntimeFailed(ProxyMode.RootTun)
        service.sendClashStopped(error)
    }
}

internal fun RuntimeSnapshot.toRootTunStatus(spec: RuntimeSpec?): RootTunStatus {
    val state = when (phase) {
        RuntimePhase.Idle -> RootTunState.Idle
        RuntimePhase.Starting -> RootTunState.Starting
        RuntimePhase.Running -> RootTunState.Running
        RuntimePhase.Stopping -> RootTunState.Stopping
        RuntimePhase.Failed -> RootTunState.Failed
    }
    return RootTunStatus(
        state = state,
        running = state.isActive,
        lastError = lastError,
        profileUuid = profileUuid,
        profileName = profileName,
        runtimeReady = phase == RuntimePhase.Running,
        controllerReady = true,
        startedAt = startedAt,
        staticPlanFingerprint = spec?.staticPlanFingerprint,
        transportFingerprint = spec?.transportFingerprint,
        overrideFingerprint = effectiveFingerprint ?: spec?.effectiveFingerprint,
        profileFingerprint = spec?.profileFingerprint,
    )
}
