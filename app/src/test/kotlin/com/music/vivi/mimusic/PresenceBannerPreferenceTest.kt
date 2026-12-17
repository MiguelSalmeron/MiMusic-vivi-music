package com.music.vivi.mimusic

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import com.music.vivi.constants.DEFAULT_MIMUSIC_PRESENCE_BANNER
import com.music.vivi.constants.MimusicPresenceBannerKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PresenceBannerPreferenceTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun visibleByDefaultAndPersistsBothChoices() = runBlocking {
        val file = folder.root.resolve("settings.preferences_pb")
        suspend fun checkAndSet(expected: Boolean?, next: Boolean?) {
            val job = Job()
            try {
                val store = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) { file }
                val prefs = store.data.first()
                assertEquals(expected, prefs[MimusicPresenceBannerKey])
                assertEquals(expected ?: true, prefs[MimusicPresenceBannerKey] ?: DEFAULT_MIMUSIC_PRESENCE_BANNER)
                if (next != null) store.edit { it[MimusicPresenceBannerKey] = next }
            } finally {
                job.cancelAndJoin()
            }
        }
        checkAndSet(null, false)
        checkAndSet(false, true)
        checkAndSet(true, null)
    }
}
