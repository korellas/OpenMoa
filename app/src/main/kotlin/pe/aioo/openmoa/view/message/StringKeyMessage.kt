package pe.aioo.openmoa.view.message

import pe.aioo.openmoa.hangul.SwipeDirection
import pe.aioo.openmoa.stats.KeyStroke
import pe.aioo.openmoa.stats.ContextCorrection

class StringKeyMessage(
    val key: String,
    val stroke: KeyStroke? = null,
    val gestureContinuation: Boolean = false,
    val codaCandidate: String? = null,
    val swipe: SwipeDirection? = null,
    val corrected: Boolean = false,
    val correction: ContextCorrection? = null,
) : BaseKeyMessage()
