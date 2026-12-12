package com.amamiyakokoro.box.data.controller

import com.amamiyakokoro.box.core.model.ConnectionSnapshot
import com.amamiyakokoro.box.data.model.TrafficStatisticsBuckets
import com.amamiyakokoro.box.domain.model.TrafficData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TrafficSnapshotTest {
    @Test
    fun attributedBytesDoNotReappearAtTheNextRoundedGiBStep() {
        val mib = 1024L * 1024L
        val start = ConnectionSnapshot(downloadTotal = 2048 * mib)
        val first = start.copy(downloadTotal = start.downloadTotal + 5 * mib)
        val second = first.copy(downloadTotal = first.downloadTotal + 6 * mib)

        assertNull(first.trafficTotals().unattributedSince(start.trafficTotals(), TrafficData(0, 5 * mib)))
        assertNull(second.trafficTotals().unattributedSince(first.trafficTotals(), TrafficData(0, 6 * mib)))
        assertEquals(11 * mib, second.trafficTotals().download - start.trafficTotals().download)
    }

    @Test
    fun onlyBytesMissingFromLiveConnectionsAreUnattributed() {
        val before = ConnectionSnapshot(uploadTotal = 100, downloadTotal = 1_000)
        val after = ConnectionSnapshot(uploadTotal = 123, downloadTotal = 1_055)
        val remaining = after.trafficTotals().unattributedSince(before.trafficTotals(), TrafficData(23, 30))
        assertEquals(TrafficStatisticsBuckets.buildUnattributedRecord(0, 25), remaining)
        assertEquals(
            TrafficStatisticsBuckets.buildUnattributedRecord(23, 55),
            after.trafficTotals().unattributedSince(before.trafficTotals(), TrafficData.ZERO),
        )
    }
}
