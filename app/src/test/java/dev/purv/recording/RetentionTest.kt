package dev.purv.recording

import dev.purv.storage.RetentionManager
import org.junit.Assert.assertEquals
import org.junit.Test

class RetentionTest {
    @Test fun cutoffAtEachWindow() {
        val retention = RetentionManager()
        for (minutes in listOf(5, 10, 15, 30, 60)) {
            val window = minutes * 60L * SAMPLE_RATE
            assertEquals(0L, retention.cutoff(window - 1, minutes))
            assertEquals(0L, retention.cutoff(window, minutes))
            assertEquals(1L, retention.cutoff(window + 1, minutes))
        }
    }
}
