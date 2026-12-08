/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.screens.wrapped

import androidx.compose.runtime.compositionLocalOf

internal val LocalWrappedManager = compositionLocalOf<WrappedManager> { error("No WrappedManager found!") }
