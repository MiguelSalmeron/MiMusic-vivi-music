package com.music.vivi.playback

import android.os.Build

internal fun canUseShowWhenLockedApi(sdkInt: Int): Boolean =
    sdkInt >= Build.VERSION_CODES.O_MR1
