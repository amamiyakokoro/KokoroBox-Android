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
import android.content.Intent
import com.amamiyakokoro.box.core.util.PollingTimerSpecs
import com.amamiyakokoro.box.core.util.runCatchingCancellable
import com.amamiyakokoro.box.service.common.constants.Intents
import com.amamiyakokoro.box.service.common.util.appContextOrSelf
import com.amamiyakokoro.box.service.runtime.config.ServiceStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import timber.log.Timber
import java.util.UUID

internal fun RootTunState.shouldReloadUpdatedProfile(active: UUID?, updated: UUID): Boolean =
    active == updated && (this == RootTunState.Running || this == RootTunState.Starting)

/** Each reload reads the full current spec. Keep the latest request while the worker is busy. */
@OptIn(FlowPreview::class)
internal class RootTunReloadQueue(
    scope: CoroutineScope,
    debounceMillis: Long = PollingTimerSpecs.RootTunReloadDebounce.initialDelayMillis,
) {
    private val requests = Channel<suspend () -> Unit>(Channel.CONFLATED)

    init {
        scope.launch {
            requests.receiveAsFlow().debounce(debounceMillis).collect { reload ->
                runCatchingCancellable { reload() }
                    .onFailure { Timber.w(it, "Root TUN reload failed") }
            }
        }
    }

    fun enqueue(reload: suspend () -> Unit) {
        requests.trySend(reload)
    }
}

object RootTunReloadScheduler {
    enum class Reason {
        PROFILE_CHANGED,
        PROFILE_OVERRIDE_CHANGED,
        PROFILE_UPDATED,
    }

    private val queue = RootTunReloadQueue(CoroutineScope(SupervisorJob() + Dispatchers.Default))
    private val retryDelays = longArrayOf(0L, 250L, 500L, 1000L)

    internal fun onProfileUpdated(context: Context, uuid: UUID) {
        val state = RootTunStateStore(context).snapshot().state
        if (state.shouldReloadUpdatedProfile(ServiceStore().activeProfile, uuid)) {
            schedule(context, Reason.PROFILE_UPDATED)
        }
    }

    fun schedule(context: Context, reason: Reason) {
        val appContext = context.appContextOrSelf
        queue.enqueue {
            val store = RootTunStateStore(appContext)
            for ((attempt, waitMillis) in retryDelays.withIndex()) {
                delay(waitMillis)
                val status = store.snapshot()
                if (status.state != RootTunState.Running && status.state != RootTunState.Starting) return@enqueue
                val result = runCatchingCancellable {
                    RootTunServiceBridge.reload(appContext, reason.name)
                }.getOrElse { RootTunOperationResult(false, it.message) }
                if (result.success) return@enqueue
                Timber.w("Root TUN reload failed (%s): %s", reason, result.error)
                if (attempt == retryDelays.lastIndex || !store.snapshot().state.isActive) {
                    notifyFailure(appContext, result.error ?: "Root TUN reload failed")
                    return@enqueue
                }
            }
        }
    }

    private fun notifyFailure(context: Context, error: String) {
        runCatching {
            context.sendBroadcast(
                Intent(Intents.actionRootRuntimeFailed(context.packageName))
                    .setPackage(context.packageName)
                    .putExtra("error", error),
            )
        }
    }
}
