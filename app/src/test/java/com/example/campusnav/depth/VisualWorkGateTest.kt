package com.example.campusnav.depth

import org.junit.Assert.*
import org.junit.Test

class VisualWorkGateTest {
    @Test fun onlyOneMatchRunsAndStartsAreRateLimited() {
        val gate = VisualWorkGate(800)
        val first = gate.tryStart(1000)
        assertNotNull(first)
        assertNull(gate.tryStart(2000))
        gate.finish()
        assertNull(gate.tryStart(1799))
        assertNotNull(gate.tryStart(1800))
    }

    @Test fun invalidatedResultCannotBecomeCurrentAfterCompletion() {
        val gate = VisualWorkGate(0)
        val old = gate.tryStart(100)!!
        gate.invalidate()
        assertFalse(gate.isCurrent(old))
        gate.finish()
        val current = gate.tryStart(101)!!
        assertTrue(gate.isCurrent(current))
        assertFalse(gate.isCurrent(old))
    }
}
