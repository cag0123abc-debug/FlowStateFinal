package com.flowstate.app

/**
 * One interface for both AI backends. The chat, action parser, approval flow and
 * database code only ever talk to this interface, so switching engines does not
 * touch user data or app functionality.
 */
interface AiEngine {
    val label: String

    /** Called off the UI thread. modelPath is ignored by cloud engines. */
    fun activate(modelPath: String, onStatus: (String) -> Unit): EngineActivation

    /** Blocking call; must be invoked from a background thread/coroutine. */
    fun generate(prompt: String, maxTokens: Int): String

    fun getStatus(): String
    fun diagnostics(): String
    fun cancelGeneration()
}

data class EngineActivation(val ok: Boolean, val error: String = "")
