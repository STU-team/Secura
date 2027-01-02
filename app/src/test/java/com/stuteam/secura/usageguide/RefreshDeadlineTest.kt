package com.stuteam.secura.usageguide

import org.junit.Assert.*
import org.junit.Test

class RefreshDeadlineTest {
    private val timer = RefreshDeadline()

    @Test fun continuousContentChangesCannotStarveRecognition() {
        assertEquals(1100L, timer.request(0, 1100))
        assertEquals(470L, timer.request(50, 420))
        for (now in 60L..470L step 10) assertNull(timer.request(now, 420))
        timer.clear()
        assertEquals(1570L, timer.request(470, 1100))
    }

    @Test fun navigationTakesPriorityAndLaterSignalsCannotDelayIt() {
        assertEquals(520L, timer.request(100, 420))
        assertEquals(240L, timer.request(120, 120))
        assertNull(timer.request(120, 120))
        assertNull(timer.request(150, 420))
    }

    @Test fun exitCancelsOldDeadlineAndResumeRefreshesImmediately() {
        timer.request(100, 120)
        timer.clear()
        assertEquals(300L, timer.request(300, 0))
        assertNull(timer.request(300, 1100))
    }
}
