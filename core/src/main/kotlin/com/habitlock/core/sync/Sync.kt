package com.habitlock.core.sync

import com.habitlock.core.model.Category
import com.habitlock.core.model.Entry
import com.habitlock.core.model.Habit
import com.habitlock.core.model.Status
import com.habitlock.core.model.Synced

data class Changes(
    val categories: List<Category> = emptyList(),
    val habits: List<Habit> = emptyList(),
    val entries: List<Entry> = emptyList(),
) {
    val isEmpty get() = categories.isEmpty() && habits.isEmpty() && entries.isEmpty()
}

/** The latest edit wins; the server's copy wins ties. */
fun <T : Synced> newest(local: T?, remote: T): T = if (local != null && local.updatedAt > remote.updatedAt) local else remote

/**
 * Like [newest], except that a failure recorded by the clock never overrides something the user
 * did. Otherwise a phone that was offline would fail a habit already completed on another one.
 */
fun mergeEntry(local: Entry?, remote: Entry): Entry {
    if (local == null) return remote
    fun decided(e: Entry) = !e.auto && e.status != Status.Open
    return when {
        local.auto && decided(remote) -> remote
        remote.auto && decided(local) -> local
        else -> newest(local, remote)
    }
}

/** The device's own database. */
interface SyncStore {
    suspend fun pending(): Changes

    /** Merges rows from the server, in one transaction. Local rows that win stay pending. */
    suspend fun merge(remote: Changes)

    /** Marks rows as uploaded, unless they changed again since [sent] was read. */
    suspend fun markSent(sent: Changes)

    suspend fun cursor(): String?
    suspend fun setCursor(cursor: String)
}

interface SyncRemote {
    /** Rows stored on the server since [cursor], and the cursor for next time. */
    suspend fun pull(cursor: String?): Pair<Changes, String?>
    suspend fun push(changes: Changes)
}

class SyncEngine(private val store: SyncStore, private val remote: SyncRemote) {
    /** Pulls before pushing, so conflicts are settled on this device with full information. */
    suspend fun sync() {
        val (incoming, cursor) = remote.pull(store.cursor())
        if (!incoming.isEmpty) store.merge(incoming)
        if (cursor != null) store.setCursor(cursor)
        // Edits can land while a push is in flight, so go around again a few times.
        repeat(3) {
            val outgoing = store.pending()
            if (outgoing.isEmpty) return
            remote.push(outgoing)
            store.markSent(outgoing)
        }
    }
}
