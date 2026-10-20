package com.music.vivi.extensions

import com.music.vivi.models.MediaMetadata
import com.music.vivi.models.PersistPlayerState
import com.music.vivi.models.PersistQueue
import org.junit.Assert.assertEquals
import org.junit.Test

class QueueRestoreTest {
    private val queue = PersistQueue(
        title = "Saved queue",
        items = List(3) { MediaMetadata("song-$it", "Song $it", emptyList(), 180) },
        mediaItemIndex = 1,
        position = 12_000L,
    )

    private fun state(index: Int, position: Long) = PersistPlayerState(
        playWhenReady = true,
        repeatMode = 0,
        shuffleModeEnabled = false,
        volume = 0.75f,
        currentPosition = position,
        currentMediaItemIndex = index,
        playbackState = 3,
    )

    @Test
    fun restoresLatestPositionBeforeLoadingQueue() {
        val restored = queue.withPlayerState(state(2, 45_000L))

        assertEquals(2, restored.mediaItemIndex)
        assertEquals(45_000L, restored.position)
        assertEquals(queue.items, restored.items)
        assertEquals(queue.title, restored.title)
    }

    @Test
    fun missingStatePreservesQueuePosition() {
        assertEquals(queue, queue.withPlayerState(null))
    }

    @Test
    fun staleStateOutsideQueueFallsBackToQueueSnapshot() {
        assertEquals(queue, queue.withPlayerState(state(3, 90_000L)))
        assertEquals(queue, queue.withPlayerState(state(-1, 90_000L)))
    }

    @Test
    fun invalidQueueIndexIsClamped() {
        assertEquals(2, queue.copy(mediaItemIndex = 100).withPlayerState(null).mediaItemIndex)
        assertEquals(0, queue.copy(mediaItemIndex = -1).withPlayerState(null).mediaItemIndex)
    }

    @Test
    fun negativePositionsBecomeZero() {
        assertEquals(0L, queue.withPlayerState(state(1, -1L)).position)
        assertEquals(0L, queue.copy(position = -1L).withPlayerState(null).position)
    }

    @Test
    fun emptyQueueHasSafePosition() {
        val restored = queue.copy(items = emptyList()).withPlayerState(state(2, 45_000L))

        assertEquals(0, restored.mediaItemIndex)
        assertEquals(0L, restored.position)
        assertEquals(emptyList<MediaMetadata>(), restored.items)
    }
}
