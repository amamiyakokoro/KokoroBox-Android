package com.amamiyakokoro.box.presentation.viewmodel

import com.amamiyakokoro.box.core.model.Proxy
import com.amamiyakokoro.box.data.model.ProxySortMode
import com.amamiyakokoro.box.domain.model.ProxyGroupInfo
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProxyActionsTest {
    private fun node(name: String, delay: Int) = Proxy(name, name, "", Proxy.Type.Vmess, delay)
    private val group = ProxyGroupInfo("group", Proxy.Type.Selector, listOf(node("A", 10), node("B", 20)), "A")

    @Test
    fun rejectingTheLatestRequestRestoresTheConfirmedNode() = runBlocking {
        val selections = PendingProxySelections()
        val groups = selections.visibleGroups(MutableStateFlow(listOf(group)))
        val first = selections.begin("group", "B")
        val second = selections.begin("group", "B")
        assertFalse(selections.finish(first))
        assertEquals("B", groups.first().single().now)
        assertTrue(selections.finish(second))
        assertEquals("A", groups.first().single().now)
    }

    @Test
    fun freshSnapshotsReplaceLatenciesAndFilterHiddenGroups() = runBlocking {
        val source = MutableStateFlow(listOf(group))
        val groups = PendingProxySelections().visibleGroups(source)
        assertEquals(10, groups.first().single().proxies.first().delay)
        val replacement = group.copy(proxies = listOf(node("A", 78), node("B", 51)))
        source.value = listOf(group.copy(name = "hidden", hidden = true), replacement)
        assertEquals(listOf(replacement), groups.first())
    }

    @Test
    fun latencySortPlacesUnknownThenFailedNodesAfterMeasuredNodes() = runBlocking {
        val scope = CoroutineScope(coroutineContext + Job())
        try {
            val nodes = listOf(node("failed", -1), node("slow", 90), node("unknown", 0), node("fast", 30))
            val sorted = ProxyGroupSorter().bind(
                scope,
                MutableStateFlow(listOf(group.copy(proxies = nodes))),
                MutableStateFlow(ProxySortMode.BY_LATENCY),
            )
            val result = withTimeout(2_000) { sorted.first { it.isNotEmpty() } }
            assertEquals(listOf(30, 90, 0, -1), result.single().proxies.map { it.delay })
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun eachBatchReadsTheLatestLimitWithoutACollector() = runBlocking {
        val setting = MutableStateFlow(16)
        for (value in listOf(16, 24, 32, 8, 99)) {
            setting.value = value
            val release = CompletableDeferred<Unit>()
            var active = 0
            var peak = 0
            val job = launch {
                runProxyChecks(List(40) { it.toString() }, setting) {
                    active++
                    peak = maxOf(peak, active)
                    release.await()
                    active--
                }
            }
            yield()
            yield()
            release.complete(Unit)
            job.join()
            assertEquals(if (value == 99) 8 else value, peak)
        }
    }
}
