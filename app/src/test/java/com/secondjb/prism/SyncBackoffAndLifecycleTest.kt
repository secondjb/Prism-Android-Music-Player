package com.secondjb.prism

import com.secondjb.prism.ui.screens.sync.computeReconnectDelayMs
import org.junit.Assert.assertEquals
import org.junit.Test

class SyncBackoffAndLifecycleTest {

    @Test
    fun `computeReconnectDelayMs applies exponential backoff capped at 30 seconds`() {
        assertEquals(3_500L, computeReconnectDelayMs(0))
        assertEquals(7_000L, computeReconnectDelayMs(1))
        assertEquals(14_000L, computeReconnectDelayMs(2))
        assertEquals(28_000L, computeReconnectDelayMs(3))
        assertEquals(30_000L, computeReconnectDelayMs(4))
        assertEquals(30_000L, computeReconnectDelayMs(10))
    }
}
