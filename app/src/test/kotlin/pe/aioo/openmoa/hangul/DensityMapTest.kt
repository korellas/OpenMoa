package pe.aioo.openmoa.hangul

import org.junit.Assert.*
import org.junit.Test
import pe.aioo.openmoa.stats.*

class DensityMapTest {
    private val cells = mapOf("ㄷ" to KeyCell(0,0), "ㅇ" to KeyCell(0,1))
    private fun tap(key: String, y: Float, prompt: String, target: String = key) =
        KeyContact(key,.5f,y,target,null,null, physical = PhysicalTouch(key,.5f,y,"compact",prompt),
            role = TouchRole.ONSET)

    @Test fun frozenLookupSurvivesReloadAndScoresUnseenPassage() {
        val training = List(16) { tap("ㄷ",.85f,"1") } + List(16) { tap("ㅇ",.75f,"1") }
        val check = tap("ㅇ",.03f,"2","ㄷ")
        val trial = DensityMap.replay(cells,"compact",training+check)!!
        assertEquals(1,trial.onset.gained)
        assertEquals(0,trial.onset.lost)
        assertEquals("ㄷ",trial.map.keyAt("ㅇ",.5f,.03f))
        assertEquals("ㅇ",trial.map.keyAt("ㅇ",.5f,.6f))
        val restored = DensityMap.decode(cells,trial.map.encode())!!
        assertEquals(trial.map.id,restored.id)
        assertNull(restored.keyAt("띄어쓰기",.5f,.5f))
        assertNull(DensityMap.replay(cells,"wide",training+check))
        assertNull(DensityMap.replay(cells,"compact",training))
        val relabeled = DensityMap.replay(cells,"compact",training+check.copy(intended="ㅇ"))!!
        assertEquals(trial.map.encode(),relabeled.map.encode())
        assertEquals(1,relabeled.onset.lost)
    }
    @Test fun ordinaryBinsMoveSharedEdgeOnlyWhereBothSidesHaveSamples() {
        val boxes = mapOf("ㄷ" to KeyBox(0,0,100,100), "ㅇ" to KeyBox(0,100,100,200),
            "␣" to KeyBox(0,200,100,300))
        fun biased(row: Int) = LongArray(64).apply { this[row*8+3] = 40 }
        assertNull(DensityMap.fromOrdinary(cells, boxes, emptyMap()))
        val model = DensityMap.fromOrdinary(cells, boxes, mapOf("ㄷ" to biased(6), "ㅇ" to biased(6)))!!
        assertEquals("ㄷ",model.keyAt("ㅇ",.45f,.04f))
        assertEquals("ㅇ",model.keyAt("ㅇ",.45f,.5f))
        assertEquals("␣",model.keyAt("␣",.45f,.04f))
        val restored = DensityMap.decode(cells,model.encode(),boxes.keys)!!
        assertEquals(model.keyAt("ㅇ",.45f,.04f),restored.keyAt("ㅇ",.45f,.04f))
    }

    @Test fun wideSpaceAndPartialSharedEdgesUsePhysicalGeometry() {
        val boxes = mapOf("ㄷ" to KeyBox(0,0,100,100), "ㅇ" to KeyBox(100,0,200,100),
            "␣" to KeyBox(0,100,200,200), "⏎" to KeyBox(210,100,290,200))
        val letters = mapOf("ㄷ" to KeyCell(0,0), "ㅇ" to KeyCell(1,0))
        val trained = List(24) { tap("␣",.16f,"keytap.space").copy(role = null) }
        val replay = DensityMap.replay(letters,"compact",trained + tap("ㄷ",.99f,"2","␣"), boxes = boxes)!!
        assertEquals(1,replay.functions.gained)
        val restored = DensityMap.decode(letters,replay.map.encode(),boxes.keys)!!
        assertEquals("␣",restored.keyAt("ㄷ",.8f,.99f))
        assertEquals("␣",restored.keyAt("ㅇ",.2f,.99f))
        assertEquals("ㅇ",restored.keyAt("ㅇ",.2f,.55f))
        assertEquals("⏎",restored.keyAt("⏎",0f,.5f))
        assertNull(DensityMap.decode(letters,replay.map.encode(),boxes.keys - "␣"))
    }
}
