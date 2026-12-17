package com.music.vivi.utils

import androidx.datastore.preferences.core.PreferencesFileSerializer
import androidx.datastore.preferences.core.mutablePreferencesOf
import com.music.vivi.constants.DarkModeKey
import com.music.vivi.constants.DataSyncIdKey
import com.music.vivi.constants.DeeplApiKey
import com.music.vivi.constants.DiscordTokenKey
import com.music.vivi.constants.InnerTubeCookieKey
import com.music.vivi.constants.LastFMSessionKey
import com.music.vivi.constants.ListenTogetherSessionTokenKey
import com.music.vivi.constants.MimusicBackfillLastEventIdKey
import com.music.vivi.constants.MimusicBackfillUserIdKey
import com.music.vivi.constants.OpenRouterApiKey
import com.music.vivi.constants.ProxyPasswordKey
import com.music.vivi.constants.ProxyUsernameKey
import com.music.vivi.constants.PureBlackKey
import com.music.vivi.constants.SpotifySessionKey
import com.music.vivi.constants.VisitorDataKey
import com.music.vivi.viewmodels.BackupRestoreViewModel
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupSanitizationTest {

    @Test
    fun autoBackupSanitizerStripsAllSecretsAndPreservesNormalPreferences() = runBlocking {
        val original = mutablePreferencesOf(
            DarkModeKey to "ON",
            PureBlackKey to true,
            InnerTubeCookieKey to "SAPISID=secret-cookie",
            VisitorDataKey to "visitor-secret",
            DataSyncIdKey to "sync-secret",
            DiscordTokenKey to "discord-secret",
            LastFMSessionKey to "lastfm-secret",
            SpotifySessionKey to "spotify-secret",
            ProxyUsernameKey to "proxy-user",
            ProxyPasswordKey to "proxy-pass",
            ListenTogetherSessionTokenKey to "lt-secret",
            OpenRouterApiKey to "or-secret",
            DeeplApiKey to "deepl-secret",
            MimusicBackfillLastEventIdKey to 42L,
            MimusicBackfillUserIdKey to "user-123",
        )
        val raw = ByteArrayOutputStream().also {
            PreferencesFileSerializer.writeTo(original, it)
        }.toByteArray()

        val sanitizedOut = ByteArrayOutputStream()
        AutoBackupHelper.sanitizePreferences(ByteArrayInputStream(raw), sanitizedOut)

        val restored = PreferencesFileSerializer.readFrom(ByteArrayInputStream(sanitizedOut.toByteArray()))
        assertEquals("ON", restored[DarkModeKey])
        assertEquals(true, restored[PureBlackKey])

        assertNull(restored[InnerTubeCookieKey])
        assertNull(restored[VisitorDataKey])
        assertNull(restored[DataSyncIdKey])
        assertNull(restored[DiscordTokenKey])
        assertNull(restored[LastFMSessionKey])
        assertNull(restored[SpotifySessionKey])
        assertNull(restored[ProxyUsernameKey])
        assertNull(restored[ProxyPasswordKey])
        assertNull(restored[ListenTogetherSessionTokenKey])
        assertNull(restored[OpenRouterApiKey])
        assertNull(restored[DeeplApiKey])
        assertNull(restored[MimusicBackfillLastEventIdKey])
        assertNull(restored[MimusicBackfillUserIdKey])
    }

    @Test
    fun deleteSqliteSidecarsRemovesWalShmAndJournalLeavingDbFileIntact() {
        val dir = Files.createTempDirectory("sqlite-restore-test").toFile()
        try {
            val db = File(dir, "song.db").apply { writeText("db") }
            val wal = File(dir, "song.db-wal").apply { writeText("wal") }
            val shm = File(dir, "song.db-shm").apply { writeText("shm") }
            val journal = File(dir, "song.db-journal").apply { writeText("journal") }

            BackupRestoreViewModel.deleteSqliteSidecars(db)

            assertTrue(db.exists())
            assertFalse(wal.exists())
            assertFalse(shm.exists())
            assertFalse(journal.exists())
        } finally {
            dir.deleteRecursively()
        }
    }
}
