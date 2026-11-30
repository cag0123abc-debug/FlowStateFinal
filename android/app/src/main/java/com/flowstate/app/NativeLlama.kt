package com.flowstate.app

/**
 * Thin JNI facade over the bundled llama.cpp CPU runtime.
 * All calls that can load, warm up or run a model must happen off the UI thread.
 */
class NativeLlama {
    external fun loadModel(path: String): String
    external fun warmUp(): String
    external fun selfTest(): String
    external fun generate(prompt: String, maxTokens: Int): String
    external fun cancelGeneration()
    external fun getStatus(): String
    external fun getDiagnostics(): String
    external fun unload()

    companion object {
        init {
            System.loadLibrary("flowstate-ai")
        }
    }
}
