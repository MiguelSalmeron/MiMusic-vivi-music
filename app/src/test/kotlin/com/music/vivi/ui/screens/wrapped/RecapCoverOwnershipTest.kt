package com.music.vivi.ui.screens.wrapped

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class RecapCoverOwnershipTest {
    @get:Rule val temp = TemporaryFolder()

    @Test
    fun onlyKnownAutomaticLegacyPathCanMigrateWithoutConsent() {
        val root = temp.newFolder()
        val legacy = File(root, "recap_covers/week.png").toURI().toString()
        assertTrue(RecapCoverGenerator.isLegacyAutomaticCover(root, "week", legacy))
        assertFalse(RecapCoverGenerator.isLegacyAutomaticCover(root, "other", legacy))
        assertFalse(RecapCoverGenerator.isLegacyAutomaticCover(root, "week", "content://photos/123"))
        assertFalse(RecapCoverGenerator.isLegacyAutomaticCover(root, "week", File(root, "custom/week.png").toURI().toString()))
        assertFalse(RecapCoverGenerator.isLegacyAutomaticCover(root, "week", null))
    }
}
