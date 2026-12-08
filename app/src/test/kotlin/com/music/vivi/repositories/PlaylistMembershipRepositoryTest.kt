package com.music.vivi.repositories

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PlaylistMembershipRepositoryTest {
    @get:Rule val temp = TemporaryFolder()

    @Test
    fun resumesBeyondThreePagesAfterRepositoryRestart() = runBlocking {
        val directory = temp.newFolder()
        val calls = mutableListOf<String?>()
        val fetch: suspend (String, String?) -> PlaylistMembershipPage = { _, token ->
            calls += token
            val page = token?.toInt() ?: 0
            PlaylistMembershipPage(listOf("s$page"), if (page < 5) (page + 1).toString() else null, "Private")
        }
        var repository = PlaylistMembershipRepository(directory, { "account-a" }, fetch)
        assertFalse(repository.syncRemotePlaylist("p").getOrThrow().isComplete)
        repository = PlaylistMembershipRepository(directory, { "account-a" }, fetch)
        assertFalse(repository.syncRemotePlaylist("p").getOrThrow().isComplete)
        assertTrue(repository.syncRemotePlaylist("p").getOrThrow().isComplete)
        assertEquals(listOf(null, "1", "2", "3", "4", "5"), calls)
        assertEquals((0..5).map { "s$it" }, repository.getRemoteSnapshot("p")!!.songIds)
    }

    @Test
    fun interruptedRefreshKeepsPreviousCompleteSnapshot() = runBlocking {
        var refreshing = false
        val repository = PlaylistMembershipRepository(temp.newFolder(), { "account-a" }) { _, token ->
            if (!refreshing) PlaylistMembershipPage(listOf("old"), null, "Title")
            else if (token == null) PlaylistMembershipPage(listOf("new"), "next", "Title")
            else error("offline")
        }
        repository.syncRemotePlaylist("p").getOrThrow()
        refreshing = true
        assertTrue(repository.syncRemotePlaylist("p").isFailure)
        val visible = repository.getRemoteSnapshot("p")!!
        assertTrue(visible.isComplete)
        assertEquals(listOf("old"), visible.songIds)
        assertEquals("next", repository.getAllRemoteSnapshots(stagingOnly = true).values.single().continuation)
    }

    @Test
    fun logoutInvalidatesSnapshotsAndRejectsDelayedOldWrites() = runBlocking {
        var cookie: String? = "account-a"
        val repository = PlaylistMembershipRepository(temp.newFolder(), { cookie }) { _, _ ->
            PlaylistMembershipPage(listOf("private-song"), null, "Private")
        }
        val old = repository.syncRemotePlaylist("p").getOrThrow()
        cookie = null
        repository.onAccountChanged(cookie)
        assertTrue(repository.getAllRemoteSnapshots().isEmpty())
        assertFalse(repository.saveRemoteSnapshot(old))
        cookie = "account-b"
        repository.onAccountChanged(cookie)
        assertNull(repository.getRemoteSnapshot("p"))
    }

    @Test
    fun accountSwitchCancelsTransferAndCannotPublishItsResult() = runBlocking {
        var cookie: String? = "account-a"
        val started = CompletableDeferred<Unit>()
        val blocked = CompletableDeferred<Unit>()
        val repository = PlaylistMembershipRepository(temp.newFolder(), { cookie }) { _, token ->
            if (token == null) PlaylistMembershipPage(listOf("private"), "next", "A")
            else {
                started.complete(Unit)
                blocked.await()
                PlaylistMembershipPage(listOf("secret"), null)
            }
        }
        val job = async { repository.syncRemotePlaylist("p") }
        started.await()
        cookie = "account-b"
        repository.onAccountChanged(cookie)
        job.join()
        assertTrue(job.isCancelled)
        assertTrue(repository.getAllRemoteSnapshots().isEmpty())
    }
}
