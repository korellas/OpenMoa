package pe.aioo.openmoa.hangul

import org.junit.Assert.*
import org.junit.Test
import pe.aioo.openmoa.stats.*

class TouchDistributionTest {
    @Test fun eachInputKeepsItsOwnPeakAndRelativeDensity() {
        val levels = FloatArray(81 * 41)
        val frequent = TouchDensity(81, 41)
        repeat(80) { frequent.add(.25f, .5f) }
        frequent.overlayNormalized(2.0, levels)
        val rare = TouchDensity(81, 41)
        repeat(2) { rare.add(.75f, .5f) }
        rare.add(.75f, 0.75f)
        rare.overlayNormalized(2.0, levels)
        assertEquals(1f, levels[20 * 81 + 20], 0f)
        assertEquals(1f, levels[20 * 81 + 60], 0f)
        assertEquals(.5f, levels[30 * 81 + 60], .001f)
    }

    @Test fun kernelsConserveMassAtEdgesAndKeepDistinctPeaks() {
        val field = TouchDensity(81, 41)
        repeat(4) { field.add(.25f,.5f) }
        field.add(.75f,.5f)
        field.add(1f,0f)
        val cells = field.smooth(3.0)
        assertEquals(6.0, cells.sum().toDouble(), .0001)
        assertEquals(4.0, (cells[20*81+20]/cells[20*81+60]).toDouble(), .001)
        assertTrue(cells[20*81+40] < cells[20*81+60])
    }

    @Test fun consistentOffsetMovesSharedEdgesButProtectsUnchangedInput() {
        val keys = listOf("ㄱ","ㄷ","ㅈ","ㅅ")
        val boxes = keys.mapIndexed { i,k ->
            val l=i%2*100
            val t=i/2*100
            k to KeyBox(l,t,l+100,t+100)
        }.toMap()
        val grid = GridCalibration(boxes)
        val samples = keys.flatMap { k -> List(9) { KeyContact(k,.5f,.7f,k,.5f,.7f) } }
        val shift = grid.recommend(samples)
        assertEquals(GridShift(0,12),shift)
        assertEquals(grid.moved(boxes.getValue("ㄱ"),shift!!).b,grid.moved(boxes.getValue("ㅈ"),shift).t)
        assertNull(grid.recommend(samples + KeyContact("ㅈ",.4f,.03f,null,null,null,retained=true)))
        assertEquals(GridShift(0,8),grid.recommend(samples + KeyContact("ㅈ",.4f,.085f,null,null,null,retained=true)))
        val diagonal = samples.map { it.copy(x=.68f) }
        assertEquals(GridShift(0,12), grid.recommend(diagonal + KeyContact("ㄷ",.001f,.6f,null,null,null,retained=true)))
        assertNull(grid.recommend(samples.filter { it.key == "ㄱ" }))
    }

    @Test fun spreadAndOneEdgeTouchLimitTheShiftWithoutHidingTheBias() {
        val boxes = "ㅂㅈㄷㅁㄴㅇㅋㅌㅊ".mapIndexed { i, key ->
            val x = (i%3)*100
            val y = (i/3)*100
            key.toString() to KeyBox(x,y,x+100,y+100)
        }.toMap()
        val grid = GridCalibration(boxes)
        val samples = boxes.keys.flatMap { key ->
            List(30) { i -> KeyContact(key,.5f,.62f + ((i*7)%11-5)*.025f,key,null,null) } +
                KeyContact(key,.5f,.075f,key,null,null)
        }
        for (data in listOf(samples, samples + samples))
            assertEquals(GridShift(0,7), grid.recommend(data))
        assertNull(grid.recommend(samples.map { it.copy(y=.5f) }))
    }

    @Test fun twoOffsetCloudsCanSupportALocalBoundaryWithoutTypos() {
        val grid = GridCalibration(mapOf("ㄷ" to KeyBox(0,0,100,100),"ㅈ" to KeyBox(0,100,100,200)))
        fun points(key: String, y: Float) = List(12) { KeyContact(key,.5f,y,key,.5f,y) }
        val samples = points("ㄷ",.7f) + points("ㅈ",.68f)
        fun fit(data: List<KeyContact>) = grid.localFit(data) { it.donor == "ㅈ" && it.target == "ㄷ" && it.side == ContactBoundary.Side.TOP }
        val result = fit(samples)!!
        assertTrue(result.marginGain > 2)
        assertEquals(6,result.checked)
        assertNull(fit(samples + KeyContact("ㅈ",.5f,.055f,null,null,null,retained=true)))
        assertEquals(5,fit(samples + KeyContact("ㅈ",.5f,.055f,"ㄷ",.5f,1.055f,retained=true))!!.rule.percent)
        assertNotNull(fit(points("ㄷ",.72f) + points("ㅈ",.5f)))
        assertNull(fit(points("ㄷ",.5f) + points("ㅈ",.5f)))
        assertNull(fit(samples.map { it.copy(adjusted = true) }))
        assertNull(fit(points("ㄷ",.7f) + points("ㅈ",.3f)))
    }
}
