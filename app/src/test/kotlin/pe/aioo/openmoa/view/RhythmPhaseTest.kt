package pe.aioo.openmoa.view

import org.junit.Assert.assertEquals
import org.junit.Test
import pe.aioo.openmoa.view.RhythmStyle.Phase

class RhythmPhaseTest {
    @Test fun fixedPositionKeepsTheEntirePopupBetweenSystemBars() {
        assertEquals(64, RhythmStyle.screenTop(64, 1952, 188, 0))
        assertEquals(914, RhythmStyle.screenTop(64, 1952, 188, 50))
        assertEquals(1764, RhythmStyle.screenTop(64, 1952, 188, 100))
        assertEquals(32, RhythmStyle.screenTop(32, 112, 188, 100))
    }

    @Test fun idleTransitionsDoNotOverlapOrChangeTheComboWindow() {
        assertEquals(Phase.LIVE, RhythmStyle.phaseAt(0))
        assertEquals(Phase.LIVE, RhythmStyle.phaseAt(599))
        assertEquals(Phase.FADE, RhythmStyle.phaseAt(600))
        assertEquals(Phase.FADE, RhythmStyle.phaseAt(RhythmScore.COMBO_MS))
        assertEquals(Phase.FADE, RhythmStyle.phaseAt(819))
        assertEquals(Phase.SPEED, RhythmStyle.phaseAt(820))
        assertEquals(Phase.SPEED, RhythmStyle.phaseAt(1999))
        assertEquals(Phase.DETAIL, RhythmStyle.phaseAt(2000))
        assertEquals(Phase.CLOSING, RhythmStyle.phaseAt(3380))
        assertEquals(Phase.CLOSING, RhythmStyle.phaseAt(3599))
        assertEquals(Phase.CLOSED, RhythmStyle.phaseAt(3600))
    }
}
