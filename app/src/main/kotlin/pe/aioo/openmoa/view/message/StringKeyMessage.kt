package pe.aioo.openmoa.view.message

import pe.aioo.openmoa.stats.KeyStroke

class StringKeyMessage(
    val key: String,
    val stroke: KeyStroke? = null,
    val gestureContinuation: Boolean = false,
    val codaCandidate: String? = null,
) : BaseKeyMessage()