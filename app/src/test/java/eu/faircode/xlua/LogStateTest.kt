package eu.faircode.xlua

import androidx.lifecycle.SavedStateHandle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

// What the log keeps when its screen is recreated, also after the process was killed
class LogStateTest {
    @Test fun filterAndDetailComeBackFromTheSavedState() {
        val saved = SavedStateHandle()
        val state = LogState(saved)
        state.updateFilter(LogFilter.ERRORS)
        state.updateDetail("com.example/10123/Get.Location")

        val restored = LogState(saved)
        assertEquals(LogFilter.ERRORS, restored.filter)
        assertEquals("com.example/10123/Get.Location", restored.detail)

        restored.updateDetail(null)
        assertNull(LogState(saved).detail)
    }

    @Test fun anUnknownSavedFilterIsAll() {
        assertEquals(LogFilter.ALL, LogState(SavedStateHandle()).filter)
        assertEquals(LogFilter.ALL, LogState(SavedStateHandle(mapOf("filter" to 99))).filter)
    }
}
