package com.writestreams.checkin.service

import com.writestreams.checkin.data.local.Checkin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class AttendanceMergeTest {

    private val instanceId = "210398428"
    private val now: LocalDateTime = LocalDateTime.of(2026, 7, 19, 9, 30)

    private fun pending(personId: String) =
        Checkin(personId, instanceId, now, "1234", "1")

    private fun synced(personId: String, sentAt: LocalDateTime = now) =
        Checkin(personId, instanceId, now, "1234", "2", breezeSyncDateTime = sentAt)

    // By default the Breeze list was requested well after the rows above were sent
    private fun plan(local: List<Checkin>, personIds: Set<String>, breezeIds: Set<String>,
                     listRequestedAt: LocalDateTime = now.plusMinutes(5)) =
        AttendanceMerge.plan(local, personIds, breezeIds, listRequestedAt)

    @Test
    fun pendingRowPresentInBreezeIsMarkedSynced() {
        val row = pending("100")
        val actions = plan(listOf(row), setOf("100"), setOf("100"))
        assertEquals(listOf(row), actions.markSynced)
        assertTrue(actions.remove.isEmpty())
    }

    @Test
    fun pendingRowAbsentFromBreezeIsLeftAloneAsOutbox() {
        val row = pending("OL_175170000_Pebbles")
        val actions = plan(listOf(row), setOf("100"), setOf("100"))
        assertTrue(actions.markSynced.isEmpty())
        assertTrue(actions.remove.isEmpty())
    }

    @Test
    fun syncedRowAbsentFromBreezeIsRemovedAsRemoteCheckout() {
        val row = synced("100")
        val actions = plan(listOf(row), setOf("100"), emptySet())
        assertEquals(listOf(row), actions.remove)
    }

    @Test
    fun rowSentWhileTheListWasInFlightIsKept() {
        // Checked in here and confirmed by Breeze after the list was requested,
        // so the list doesn't have it yet: not a remote check-out
        val row = synced("100", sentAt = now.plusSeconds(2))
        val actions = plan(listOf(row), setOf("100"), emptySet(), listRequestedAt = now)
        assertTrue(actions.remove.isEmpty())
        assertTrue(actions.record.isEmpty())
    }

    @Test
    fun rowSentJustBeforeTheListRequestIsKeptInCaseBreezeLags() {
        val row = synced("100", sentAt = now.minusSeconds(10))
        val actions = plan(listOf(row), setOf("100"), emptySet(), listRequestedAt = now)
        assertTrue(actions.remove.isEmpty())
    }

    @Test
    fun recentlySentRowIsRemovedOnceALaterListStillLeavesItOut() {
        val row = synced("100", sentAt = now)
        val later = now.plus(AttendanceMerge.RECENT_SEND_GRACE).plusSeconds(1)
        val actions = plan(listOf(row), setOf("100"), emptySet(), listRequestedAt = later)
        assertEquals(listOf(row), actions.remove)
    }

    @Test
    fun syncedRowStillPresentInBreezeIsUntouched() {
        val row = synced("100")
        val actions = plan(listOf(row), setOf("100"), setOf("100"))
        assertTrue(actions.markSynced.isEmpty())
        assertTrue(actions.remove.isEmpty())
        assertTrue(actions.record.isEmpty())
    }

    @Test
    fun breezeCheckinForKnownPersonIsRecordedLocally() {
        val actions = plan(emptyList(), setOf("200"), setOf("200"))
        assertEquals(listOf("200"), actions.record)
        assertTrue(actions.fetch.isEmpty())
    }

    @Test
    fun breezeCheckinForUnknownPersonIsFetched() {
        // e.g. a guest family added on the other tablet
        val actions = plan(emptyList(), setOf("200"), setOf("999"))
        assertEquals(listOf("999"), actions.fetch)
        assertTrue(actions.record.isEmpty())
    }

    private fun checkedOut(personId: String, wasSynced: Boolean) =
        Checkin(personId, instanceId, now, "1234", "3",
            breezeSyncDateTime = if (wasSynced) now else null, checkoutDateTime = now)

    @Test
    fun queuedCheckoutStillInBreezeIsKeptAndNotReRecorded() {
        // Checked out here while offline: Breeze still lists the person
        val row = checkedOut("100", wasSynced = true)
        val actions = plan(listOf(row), setOf("100"), setOf("100"))
        assertTrue(actions.remove.isEmpty())
        assertTrue(actions.record.isEmpty())
        assertTrue(actions.markSynced.isEmpty())
    }

    @Test
    fun queuedCheckoutGoneFromBreezeIsRemoved() {
        val row = checkedOut("100", wasSynced = true)
        val actions = plan(listOf(row), setOf("100"), emptySet())
        assertEquals(listOf(row), actions.remove)
    }

    @Test
    fun queuedCheckoutOfARecentlySentRowIsKeptForThePush() {
        // The list may predate the check-in, so leave the row for the check-out push
        val row = checkedOut("100", wasSynced = true)
        val actions = plan(listOf(row), setOf("100"), emptySet(), listRequestedAt = now)
        assertTrue(actions.remove.isEmpty())
    }

    @Test
    fun unsentCheckinThenCheckoutIsNeverMarkedSynced() {
        val row = checkedOut("100", wasSynced = false)
        val actions = plan(listOf(row), setOf("100"), setOf("100"))
        assertTrue(actions.markSynced.isEmpty())
    }
}
