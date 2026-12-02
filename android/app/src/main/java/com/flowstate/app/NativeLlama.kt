package com.flowstate.app

/**
 * JNI facade over the bundled llama.cpp CPU runtime. Kept as the on-device
 * fallback; all engine-specific setup is hidden behind AiEngine.
 */
class NativeLlama : AiEngine {
    override val label: String get() = "On-device Gemma"

    external fun loadModel(path: String): String
    external fun warmUp(): String
    external fun selfTest(): String
    override external fun generate(prompt: String, maxTokens: Int): String
    override external fun cancelGeneration()
    override external fun getStatus(): String
    external fun getDiagnostics(): String
    external fun unload()

    /** Load, warm up and self-test are three distinct, reported phases. */
    override fun activate(modelPath: String, onStatus: (String) -> Unit): EngineActivation {
        onStatus("Loading Gemma model…")
        val loadError = loadModel(modelPath)
        if (loadError.isNotBlank()) return EngineActivation(false, loadError)

        onStatus("Warming up native runtime…")
        val warmupError = warmUp()
        if (warmupError.isNotBlank()) return EngineActivation(false, warmupError)

        onStatus("Testing Gemma inference…")
        val test = selfTest()
        return if (test.startsWith("PASS", ignoreCase = true)) {
            EngineActivation(true)
        } else {
            EngineActivation(
                false,
                test.removePrefix("FAIL").trim().ifBlank { "Gemma inference test failed." }
            )
        }
    }

    override fun diagnostics(): String = getDiagnostics()

    companion object {
        init {
            runCatching { System.loadLibrary("omp") }
            System.loadLibrary("flowstate-ai")
        }
    }
}
