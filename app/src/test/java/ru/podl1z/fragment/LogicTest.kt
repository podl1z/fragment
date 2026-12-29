package ru.podl1z.fragment

import org.junit.Assert.*
import org.junit.Test
import ru.podl1z.fragment.PressSequence.Action.*

class LogicTest {
    @Test fun allDirections() {
        for (x in listOf(10f, 90f)) for (y in listOf(20f, 60f)) {
            assertEquals(Crop(10,20,80,40), crop(x,y,100-x,80-y,100,80,100,80))
        }
    }

    @Test fun cropsToFrame() {
        assertEquals(Crop(0,0,1080,2400), crop(-10f,-20f,1081f,2444f,1080,2400,1080,2400))
    }

    @Test fun scaledView() {
        assertEquals(Crop(30,40,60,80), crop(10f,20f,30f,60f,100,80,300,160))
    }

    @Test fun rejectsEmpty() {
        assertNull(crop(1f,1f,1f,4f,50,70,50,70))
        assertNull(crop(0f,0f,4f,4f,0,0,40,60))
        assertNull(crop(8f,1f,8.05f,4f,50,70,50,70))
    }

    @Test fun singlePressOnce() {
        val s = PressSequence()
        assertEquals(WAIT,s.down(50,300))
        s.release()
        assertEquals(STEP,s.timeout())
        assertEquals(NONE,s.timeout())
        assertEquals(WAIT,s.down(600,300))
    }

    @Test fun doublePressConsumesBoth() {
        val s = PressSequence()
        assertEquals(WAIT,s.down(500,300))
        s.release()
        assertEquals(CAPTURE,s.down(799,300))
        s.release()
        assertEquals(NONE,s.timeout())
        assertEquals(WAIT,s.down(990,300))
    }

    @Test fun cancelDiscardsPendingStep() {
        val s = PressSequence()
        s.down(0,300)
        s.clear()
        assertEquals(NONE,s.timeout())
        assertEquals(WAIT,s.down(150,300))
    }
    @Test fun intervalIsInclusive() {
        val s = PressSequence()
        s.down(0,300)
        s.release()
        assertEquals(CAPTURE,s.down(300,300))
        s.release()
        assertEquals(WAIT,s.down(620,300))
        s.release()
        assertEquals(WAIT,s.down(921,300))
    }

    @Test fun swipeIsDirectional() {
        assertTrue(matchesSwipe(Trigger.INWARD, true, -40f, 1f))
        assertTrue(matchesSwipe(Trigger.INWARD, false, 39f, 5f))
        assertFalse(matchesSwipe(Trigger.INWARD, true, 50f, 0f))
        assertFalse(matchesSwipe(Trigger.INWARD, false, 40f, 38f))
        assertFalse(matchesSwipe(Trigger.DOWN, true, 0f, -39f))
        assertTrue(matchesSwipe(Trigger.DOWN, true, 1f, 40f))
        assertFalse(matchesSwipe(Trigger.DOUBLE, true, 0f, 40f))
    }
}
