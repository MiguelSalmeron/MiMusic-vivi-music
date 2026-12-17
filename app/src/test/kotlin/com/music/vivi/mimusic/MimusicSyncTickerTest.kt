package com.music.vivi.mimusic

import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MimusicSyncTickerTest {

    private fun snapshot(isPlaying: Boolean) = MimusicSync.SessionSnapshot(
        videoId = "vid-1",
        title = "Song",
        artist = "Artist",
        positionMs = 12_000L,
        durationMs = 200_000L,
        playlistKey = null,
        isPlaying = isPlaying,
    )

    @Test
    fun tickerDoesNotSendHeartbeatsWhilePaused() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val presencePushes = CopyOnWriteArrayList<MimusicSync.SessionSnapshot>()
            val sessionPushes = CopyOnWriteArrayList<MimusicSync.SessionSnapshot>()
            val ticksRead = AtomicInteger(0)

            val job = MimusicSync.launchSessionTickerLoop(
                scope = scope,
                intervalMs = 15L,
                readSnapshot = {
                    ticksRead.incrementAndGet()
                    snapshot(isPlaying = false)
                },
                onPushPresence = { presencePushes += it },
                onPushSession = { sessionPushes += it },
            )

            delay(130L)
            job.cancel()

            assertTrue("Expected several ticks to run", ticksRead.get() >= 3)
            assertEquals("Paused ticker must never send presence heartbeats", 0, presencePushes.size)
            assertEquals("Paused ticker must never send session heartbeats", 0, sessionPushes.size)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun tickerSendsWhilePlayingStopsWhenPausedAndResumesOnPlay() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val current = AtomicReference(snapshot(isPlaying = true))
            val state = MimusicSync.SessionTickerState()
            val presencePushes = CopyOnWriteArrayList<MimusicSync.SessionSnapshot>()
            val sessionPushes = CopyOnWriteArrayList<MimusicSync.SessionSnapshot>()

            val job = MimusicSync.launchSessionTickerLoop(
                scope = scope,
                intervalMs = 15L,
                state = state,
                readSnapshot = { current.get() },
                onPushPresence = { presencePushes += it },
                onPushSession = { sessionPushes += it },
            )

            // Wait until at least 2 playing heartbeats have been sent.
            val deadline = System.currentTimeMillis() + 1_000L
            while (presencePushes.size < 2 && System.currentTimeMillis() < deadline) {
                delay(10L)
            }
            assertTrue("Playing ticker must send presence heartbeats", presencePushes.size >= 2)
            assertEquals(presencePushes.size, sessionPushes.size)

            // Pause playback (simulating MusicService.onPlayWhenReadyChanged already sending 1 push).
            current.set(snapshot(isPlaying = false))
            state.markPaused()
            delay(25L) // let any in-flight tick finish
            val countAfterPause = presencePushes.size
            val sessionAfterPause = sessionPushes.size

            // Across multiple subsequent ticks while paused, ZERO heartbeats are emitted.
            delay(130L)
            assertEquals("No presence polling while paused", countAfterPause, presencePushes.size)
            assertEquals("No session polling while paused", sessionAfterPause, sessionPushes.size)

            // Resume playback → heartbeats resume.
            current.set(snapshot(isPlaying = true))
            val resumeDeadline = System.currentTimeMillis() + 1_000L
            while (presencePushes.size <= countAfterPause && System.currentTimeMillis() < resumeDeadline) {
                delay(10L)
            }
            assertTrue("Heartbeats must resume when playback resumes", presencePushes.size > countAfterPause)

            // Transition to paused WITHOUT markPaused() (e.g. STATE_ENDED): emits at most ONE paused push.
            val countBeforeSilentPause = presencePushes.size
            current.set(snapshot(isPlaying = false))
            delay(130L)
            val pausedPushes = presencePushes.drop(countBeforeSilentPause).count { !it.isPlaying }
            assertEquals("Unnotified playing->paused transition sends exactly 1 paused update", 1, pausedPushes)

            job.cancel()
        } finally {
            scope.cancel()
        }
    }
}
