/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.utils

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.IOException

object ViviPrefCache {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val preferences = MutableStateFlow<Preferences?>(null)
    @Volatile
    private var isStarted = false

    fun start(context: Context) {
        if (isStarted) return
        synchronized(this) {
            if (isStarted) return
            isStarted = true
            scope.launch {
                context.dataStore.data
                    .catch { error ->
                        if (error is IOException) emit(emptyPreferences()) else throw error
                    }
                    .collect { prefs ->
                        preferences.value = prefs
                    }
            }
        }
    }

    fun <T> get(key: Preferences.Key<T>): T? {
        return preferences.value?.get(key)
    }

    fun isInitialized(): Boolean {
        return preferences.value != null
    }

    suspend fun awaitInitialized() {
        preferences.filterNotNull().first()
    }
}
