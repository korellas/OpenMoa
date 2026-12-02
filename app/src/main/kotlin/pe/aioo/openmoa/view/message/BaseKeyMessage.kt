package pe.aioo.openmoa.view.message

sealed class BaseKeyMessage

class LiteralKeyMessage(val text: String) : BaseKeyMessage()
