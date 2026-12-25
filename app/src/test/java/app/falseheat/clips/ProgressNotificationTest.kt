package app.falseheat.clips

import org.junit.Assert.*
import org.junit.Test

class ProgressNotificationTest {
    @Test fun progressDoesNotRegressDuringSeparateStreamsOrFinishBeforeMergedResult() {
        assertEquals(0, nextDisplayProgress(-1, 0))
        assertEquals(25, nextDisplayProgress(0, 25))
        assertNull(nextDisplayProgress(25, 25))
        assertNull(nextDisplayProgress(25, 10))
        assertEquals(99, nextDisplayProgress(25, 100))
        assertNull(nextDisplayProgress(99, 40))
        assertNull(nextDisplayProgress(99, 1000))
        assertEquals(100, nextDisplayProgress(99, 100, finished = true))
        assertNull(nextDisplayProgress(100, 100, finished = true))
    }
}
