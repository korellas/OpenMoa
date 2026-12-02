package pe.aioo.openmoa.hangul

import org.junit.Assert.*
import org.junit.Test
import pe.aioo.openmoa.stats.*

class AdaptiveTouchTest {
    private val model = AdaptiveTouch(mapOf("ㄱ" to KeyBox(0,0,100,100), "ㄴ" to KeyBox(100,0,200,100),
        "ㄷ" to KeyBox(0,100,100,200), "ㄹ" to KeyBox(100,100,200,200)))
    private fun sample(key: String, y: Float, intended: String?, prompt: String) =
        KeyContact(key,.5f,y,intended,null,null,retained = true, physical = PhysicalTouch(key,.5f,y,"board",prompt))

    @Test fun independentPromptsConfirmButUnlabeledAndRetainedCannotVote() {
        val trial = listOf(sample("ㄷ",.02f,"ㄱ","A"), sample("ㄷ",.04f,"ㄱ","A"),
            sample("ㄷ",.02f,"ㄱ","B"), sample("ㄷ",.08f,"ㄷ","B"), sample("ㄱ",.96f,"ㄱ","B"))
        fun evidence(points: List<KeyContact>) = model.evaluate(points,"board").single { it.rule.donor=="ㄷ" && it.rule.target=="ㄱ" }
        assertTrue(evidence(trial).checked)
        assertFalse(evidence(trial.map { it.copy(physical=it.physical!!.copy(prompt="A")) }).checked)
        assertFalse(evidence(trial.filterNot { it.key == "ㄱ" }).checked)
        assertFalse(evidence(trial + sample("ㄷ",.02f,"ㄷ","C")).checked)
        val repeated = List(7) { sample("ㄷ",.02f,"ㄱ","C") }
        assertTrue(evidence(trial + repeated + sample("ㄷ",.02f,"ㄷ","C")).checked)
        assertFalse(evidence(trial.map { it.copy(intended=null) }).checked)
        assertTrue(model.evaluate(trial,"other").none { it.checked })
    }

    @Test fun codaWidthIsFrozenOnFirstPassageAndRequiresLosslessIndependentTapEvidence() {
        fun tap(key: String, y: Float, aim: String, prompt: String) =
            sample(key, y, aim, prompt).copy(role = TouchRole.SIMPLE_CODA, plainCodaTap = true)
        val data = listOf(tap("ㄷ",.077f,"ㄱ","A"), tap("ㄷ",.04f,"ㄱ","A"),
            tap("ㄷ",.075f,"ㄱ","B"), tap("ㄷ",.12f,"ㄷ","B"), tap("ㄱ",.93f,"ㄱ","B"))
        fun fit(points: List<KeyContact>) = model.evaluate(points,"board",coda=true)
            .single { it.rule.donor == "ㄷ" && it.rule.target == "ㄱ" }
        assertEquals(8, fit(data).rule.percent)
        assertTrue(fit(data).checked)
        assertFalse(model.evaluate(data,"board").any { it.checked })
        assertFalse(fit(data + tap("ㄷ",.04f,"ㄷ","C")).checked)
        assertFalse(fit(data.map { it.copy(plainCodaTap=false) }).checked)
        assertFalse(fit(data.map { it.copy(role=TouchRole.ONSET) }).checked)
        assertFalse(fit(data.map { it.copy(physical=it.physical!!.copy(prompt="A")) }).checked)
    }

    @Test fun consistentSeamIsVisibleWhileRemainingPairIsVirtual() {
        val pairs = setOf("ㄷ|ㄱ|TOP|5","ㄹ|ㄴ|TOP|5","ㄱ|ㄴ|RIGHT|5")
        val layers = model.layers(pairs)
        assertEquals(2,layers.visible.size)
        assertEquals("ㄱ",layers.virtual.single().donor)
        assertTrue(model.layers(setOf("ㄷ|ㄱ|TOP|5","ㄱ|ㄷ|BOTTOM|5")).virtual.isEmpty())
        assertEquals("ㄹ",model.hit(100f,100f))
    }

    @Test fun confirmationUsesBothKeysAndRotatesSourcePassages() {
        val prompts = listOf("가게 근처 너른 나무", "나비가 기쁜 날에 고개를 들었다")
        val first = model.challengeText("ㄱ","ㄴ",prompts,null)!!
        val next = model.challengeText("ㄱ","ㄴ",prompts,first)!!
        assertFalse(prompts.any { first in it && next in it })
        assertNull(model.challengeText("ㅍ","ㅉ",prompts,null))
    }
}
