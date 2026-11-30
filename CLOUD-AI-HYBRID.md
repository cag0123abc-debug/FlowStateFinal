# FlowState AI: cloud-first with on-device fallback

Branch: `feature/cloud-ai-hybrid` (based on `fix/native-inference-timeout`).

## Why

The native llama.cpp engine loaded reliably but still timed out on inference,
even for tiny prompts. That points at the native runtime on the Galaxy Tab S9+,
not at the GGUF or the app logic. The end goal is a working AI assistant, so the
engine is now a replaceable component.

## Design

`AiEngine` is the only interface the UI, action parser, approval flow and Room
database see:

```kotlin
interface AiEngine {
    val label: String
    fun activate(modelPath: String, onStatus: (String) -> Unit): EngineActivation
    fun generate(prompt: String, maxTokens: Int): String
    fun getStatus(): String
    fun diagnostics(): String
    fun cancelGeneration()
}
```

Two implementations:

* `CloudAi` — **default**. OpenAI-compatible `/chat/completions` over HTTPS with
  OkHttp. Works with OpenAI, Groq, OpenRouter, Together, and Gemini's
  OpenAI-compatible endpoint by changing the base URL, model and key.
* `NativeLlama` — unchanged JNI/llama.cpp implementation, selectable as a
  fallback. Its load → warm-up → self-test phases and diagnostics are preserved.

Nothing else changed: the bounded FlowState snapshot, JSON reply parsing,
validated create/update/complete/delete actions with **Apply** approval, Room
database, backup import, class/item data and `applicationIdSuffix .ai`.

## Setup (in the app)

Open **AI settings** from the home screen or the AI panel:

* Engine: **Cloud · recommended** or **On-device Gemma**
* API base URL, e.g.:
  * OpenAI: `https://api.openai.com/v1`
  * Groq: `https://api.groq.com/openai/v1`
  * OpenRouter: `https://api.openrouter.ai/api/v1`
  * Gemini: `https://generativelanguage.googleapis.com/v1beta/openai`
* Model name, e.g. `gpt-4o-mini`, `llama-3.3-70b-versatile`, `gemini-2.0-flash`
* API key

**Test connection** runs a single tiny request and shows the raw result.
**Save & apply** switches engines immediately without restarting.

The key and settings live in app-private `SharedPreferences`. In cloud mode the
task snapshot is sent to the configured provider; the UI says so explicitly.
In native mode the bundled GGUF is installed and used as before. Selecting
cloud mode skips the 806 MB model copy entirely.

## Verification

1. Install the APK; open AI assistant — status should read `Cloud AI · Ready offline`
   without copying or loading a model (startup is immediate).
2. Open AI settings, enter endpoint/model/key, press **Test connection**. A
   working key returns `OK` (or a precise HTTP error).
3. Ask "What assignments are coming up?" — expect a JSON `kind:"answer"` reply
   and no timeout. Ask to create an item — expect a review card; nothing is
   written until **Apply** is pressed.
4. Restore a JSON backup and confirm item/class counts are unchanged.
5. Switch to **On-device Gemma**, press Save & apply — the previous native flow
   (load → warm-up → self-test) runs and diagnostics show `SELFTEST:...`.
6. Switch back to cloud — assistant works again.

## Known limitations

* Cloud mode requires internet and a key; the snapshot leaves the device.
* API key is in app-private storage, not hardware-backed encryption.
* Native engine remains unreliable on this tablet; it is kept only as a fallback.
