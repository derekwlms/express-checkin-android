package com.writestreams.checkin.service

import com.writestreams.checkin.data.local.Checkin
import java.time.Duration
import java.time.LocalDateTime

/**
 * Reconcile the local checkins table with Breeze's attendance list for the current event instance
 */
object AttendanceMerge {

    // Breeze's list can trail a check-in this tablet just sent: the list may have been read
    // before Breeze saved it, or Breeze may briefly lag. A row sent this recently isn't taken
    // as checked out elsewhere until a later list leaves it out too.
    val RECENT_SEND_GRACE: Duration = Duration.ofSeconds(60)

    data class Actions(
        val markSynced: List<Checkin>,   // local pending rows Breeze already has
        val remove: List<Checkin>,       // local rows no longer in Breeze: checked out remotely, or a
                                         // local check-out that needs no push
        val record: List<String>,        // known person ids to record as checked in locally
        val fetch: List<String>          // unknown person ids to fetch from Breeze, then record
    )

    fun plan(
        localCheckins: List<Checkin>,
        localPersonIds: Set<String>,
        breezeCheckedInIds: Set<String>,
        listRequestedAt: LocalDateTime     // when the Breeze list was requested
    ): Actions {
        val localCheckinIds = localCheckins.map { it.personId }.toSet()
        val markSynced = localCheckins.filter {
            it.breezeSyncDateTime == null && it.checkoutDateTime == null && it.personId in breezeCheckedInIds
        }
        // Rows checked out here stay until Breeze no longer has the person; unsent
        // check-ins (the outbox) and ones sent too recently to trust the list are never removed here.
        val sentBefore = listRequestedAt.minus(RECENT_SEND_GRACE)
        val remove = localCheckins.filter { row ->
            val sentRecently = row.breezeSyncDateTime?.isBefore(sentBefore) == false
            row.personId !in breezeCheckedInIds && !sentRecently &&
                (row.breezeSyncDateTime != null || row.checkoutDateTime != null)
        }
        val newIds = breezeCheckedInIds.filterNot { it in localCheckinIds }
        return Actions(
            markSynced = markSynced,
            remove = remove,
            record = newIds.filter { it in localPersonIds },
            fetch = newIds.filterNot { it in localPersonIds }
        )
    }
}
