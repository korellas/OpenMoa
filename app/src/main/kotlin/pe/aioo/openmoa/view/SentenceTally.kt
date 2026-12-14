package pe.aioo.openmoa.view

import pe.aioo.openmoa.view.RhythmScore.Grade

/**
 * Judgments of one sentence, from its first hit to Enter. Immutable: [add] returns a new tally.
 * It only reads [Grade.points]; scoring in [RhythmScore] stays as it is.
 */
internal class SentenceTally private constructor(
    private val counts: IntArray,
    /** A POOR or BAD broke the combo somewhere in the sentence. */
    val isBroken: Boolean,
) {
    constructor() : this(IntArray(Grade.entries.size), false)

    val hits: Int get() = counts.sum()

    fun count(grade: Grade): Int = counts[grade.ordinal]

    fun add(grade: Grade): SentenceTally {
        val next = counts.copyOf()
        next[grade.ordinal]++
        return SentenceTally(next, isBroken || grade.points < Grade.GOOD.points)
    }

    /** Weighted share of grade points, 0–100: KOOL 100, COOL 90, GOOD 70, POOR 30, BAD 0. */
    val score: Float
        get() = if (hits == 0) 0f else Grade.entries.sumOf { count(it) * it.points }.toFloat() / hits

    val rank: Rank get() = Rank.of(score)

    /** Shown only when earned. Most sentences get none. */
    val badge: Badge?
        get() = when {
            hits == 0 -> null
            count(Grade.KOOL) == hits -> Badge.ALL_KOOL
            !isBroken -> Badge.FULL_COMBO
            else -> null
        }

    val isStampable: Boolean get() = hits >= MIN_HITS

    enum class Rank(val minScore: Float) {
        S(95f), A(90f), B(80f), C(70f), D(60f), F(0f);

        /** The grade whose color the rank borrows. S has its own gold. */
        val ink: Grade?
            get() = when (this) {
                S -> null
                A -> Grade.KOOL
                B -> Grade.COOL
                C -> Grade.GOOD
                D -> Grade.POOR
                F -> Grade.BAD
            }

        companion object {
            fun of(score: Float): Rank = entries.first { score >= it.minScore }
        }
    }

    enum class Badge(val label: String) {
        FULL_COMBO("FULL COMBO"),
        ALL_KOOL("ALL KOOL"),
    }

    companion object {
        /** Short replies (fewer judgments) get no stamp. */
        const val MIN_HITS = 5
    }
}
