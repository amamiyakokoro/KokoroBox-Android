package com.amamiyakokoro.box.presentation.viewmodel

import com.amamiyakokoro.box.data.store.DEFAULT_HEALTH_CHECK_CONCURRENCY
import com.amamiyakokoro.box.data.store.SUPPORTED_HEALTH_CHECK_CONCURRENCY
import com.amamiyakokoro.box.domain.model.ProxyGroupInfo
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** Only the latest request for each group can finish its optimistic selection. */
internal class PendingProxySelections {
    class Request(val group: String, val proxy: String)

    private val pending = MutableStateFlow<Map<String, Request>>(emptyMap())

    fun begin(group: String, proxy: String): Request {
        val request = Request(group, proxy)
        pending.update { it + (group to request) }
        return request
    }

    fun finish(request: Request): Boolean {
        val current = pending.value
        if (current[request.group] !== request) return false
        pending.value = current - request.group
        return true
    }

    fun visibleGroups(groups: Flow<List<ProxyGroupInfo>>) = combine(groups, pending) { snapshot, requests ->
        snapshot.filterNot(ProxyGroupInfo::hidden).map { group ->
            val target = requests[group.name]?.proxy
            if (target != null && group.proxies.any { it.name == target }) group.copy(now = target) else group
        }
    }
}

internal suspend fun runProxyChecks(
    names: List<String>,
    concurrency: StateFlow<Int>,
    check: suspend (String) -> Unit,
) = coroutineScope {
    val limit = concurrency.value.takeIf { it in SUPPORTED_HEALTH_CHECK_CONCURRENCY }
        ?: DEFAULT_HEALTH_CHECK_CONCURRENCY
    val semaphore = Semaphore(limit)
    names.forEach { name ->
        launch { semaphore.withPermit { check(name) } }
    }
}
