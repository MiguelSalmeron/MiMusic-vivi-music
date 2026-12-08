package com.music.vivi.ui.screens.wrapped

import com.music.vivi.db.entities.RecapRecordEntity
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

class RecapReadStateTest {
    private val now = LocalDateTime.of(2026, 11, 8, 12, 0)
    private val closedMonth = RecapPeriod.Month(2026, 10, now)
    private val runningMonth = RecapPeriod.Month(2026, 11, now)

    @Test
    fun previewMarksDoNotConsumeTheClosedReadState() {
        val record = RecapRecordEntity(
            periodKey = closedMonth.key,
            previewOpenedAt = LocalDateTime.of(2026, 10, 20, 10, 0),
            previewCompletedAt = LocalDateTime.of(2026, 10, 20, 10, 5),
        )

        assertEquals(RecapReadState.NEW, record.readState(closedMonth))
        assertEquals(RecapReadState.SEEN, record.readState(runningMonth))
    }

    @Test
    fun closedReadMarksDoNotLeakIntoTheRunningPeriod() {
        val record = RecapRecordEntity(
            periodKey = closedMonth.key,
            openedAt = LocalDateTime.of(2026, 11, 1, 9, 0),
            completedAt = LocalDateTime.of(2026, 11, 1, 9, 10),
        )

        assertEquals(RecapReadState.SEEN, record.readState(closedMonth))
        assertEquals(RecapReadState.NEW, record.readState(runningMonth))
    }

    @Test
    fun unfinishedReadsAreReportedPerPhase() {
        val preview = RecapRecordEntity(
            periodKey = runningMonth.key,
            previewOpenedAt = LocalDateTime.of(2026, 11, 2, 9, 0),
        )
        assertEquals(RecapReadState.UNFINISHED, preview.readState(runningMonth))
        assertEquals(RecapReadState.NEW, preview.readState(closedMonth))

        val closed = RecapRecordEntity(
            periodKey = closedMonth.key,
            openedAt = LocalDateTime.of(2026, 11, 1, 9, 0),
        )
        assertEquals(RecapReadState.UNFINISHED, closed.readState(closedMonth))
    }

    @Test
    fun missingRecordIsAlwaysNew() {
        assertEquals(RecapReadState.NEW, (null as RecapRecordEntity?).readState(closedMonth))
        assertEquals(RecapReadState.NEW, (null as RecapRecordEntity?).readState(runningMonth))
    }
}
