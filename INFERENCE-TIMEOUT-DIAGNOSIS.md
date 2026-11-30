# FlowState native AI: startup inference-test timeout

Branch: `fix/native-inference-timeout` (based on `feature/flowstate-native` @ 33f123a).
Target device: Samsung Galaxy Tab S9+ (Snapdragon 8 Gen 2 for Galaxy, 8 cores, 12 GB RAM, arm64, Android).

## Symptom

At startup the automatic Gemma inference test fails with
`AI timed out after 60 seconds ...`. Importing a fresh copy of the GGUF does not
help. The user never sent a message.

## What the code actually did

The build that exhibits this behaviour ran a startup self-test in
`MainActivity`:

```kotlin
private fun verifyModelResponds() {
    val response = localAi.generate("Say hello in one short sentence.", 48).trim()
    ...
}
```

`generate()` returned one of two timeout strings produced by the single native
deadline in `flowstate_ai.cpp`:

```cpp
AbortState abort_state{started + std::chrono::seconds(60)};
llama_set_abort_callback(g_context, inference_abort_callback, &abort_state);
```

That **one 60 s wall-clock budget** began before template formatting and covered
tokenization, prompt evaluation and generation. The abort callback fires inside
`llama_decode`, so a timeout in any stage produced the same generic message. No
per-stage timing was recorded; logcat only showed "Generation started" and
"Generation finished".

At the current branch head (33f123a, "Bump native AI build for non-blocking
model startup") the self-test was **deleted** rather than fixed:

```kotlin
// Loading verifies that llama.cpp opened the GGUF and allocated its context.
// Do not run a blocking generation test during startup.
```

The app now reports `Gemma 3 1B · Ready offline` on `loadModel()` success alone.
That is the second defect: **model-load success was conflated with inference
readiness**, so a genuinely broken/slow engine is invisible until the user sends
a message.

## What was ruled out

* `loadModel()` succeeds before the failure, so the GGUF magic, `general.architecture == gemma3`,
  mmap and the 4K context allocation are all valid. A wrong or corrupt model would
  fail here with a different, immediate error.
* Re-importing a new copy re-runs the same engine path on a **freshly allocated
  context**. Since the timeout follows the runtime and not the file, re-importing
  never changes the outcome — exactly what the user reported.

## Actual cause

The failure is in the **native inference configuration and deadline design**,
not in the model file:

1. The self-test was the **first inference on a cold runtime** — ggml thread
   pools, the compute graph and the KV cache had never been exercised. All of
   that cold-start work was charged to the one 60 s request.
2. Prompt evaluation was split into **128-token micro-batches** (`BATCH_LIMIT =
   128`, `n_batch = 256`, `n_ubatch = 128`), with a fresh
   `llama_batch_init`/`llama_decode` graph submission per chunk. The history shows
   these values were progressively cut (512 -> 128 batch, 6 -> 4 threads, 768 ->
   96 generation tokens, 90 -> 60 s deadline) in an attempt to make the test pass;
   smaller batches and fewer threads actually reduce throughput and increase
   graph-submission overhead on an 8-core tablet.
3. A **single global deadline** made stage attribution impossible and could fire
   during the cold prompt evaluation, after which every retry paid the same cost.

## Fix in this branch

### Native (`flowstate_ai.cpp`)

* **Warm-up phase** (`warmUp()`): a tiny BOS decode initialises thread pools,
  graph buffers and KV cache. No sampling/generation — this is runtime init, not
  an inference test.
* **Dedicated `selfTest()`**: a small, bounded probe with its own budgets. It
  returns `PASS text=...` or `FAIL <reason>` and cannot be confused with a normal
  user response.
* **Per-stage budgets and diagnostics**: template, tokenization, prompt eval and
  generation each have their own deadline and recorded elapsed time
  (`format_ms`, `tokenize_ms`, `prompt_ms`, `first_token_ms`, `gen_ms`,
  `total_ms`, token counts, batch count, llama.cpp perf counters, abort reason).
  Exposed via `getDiagnostics()` and written to logcat under `FlowStateAI`.
* **Tab S9+ tuning**: 6 threads (matches the performance cores without
  little-core migration), `n_batch = n_ubatch = 512` so one `llama_decode`
  processes a whole prompt chunk, flash attention enabled, CPU-only
  (`n_gpu_layers = 0`) — no WebView, no cloud fallback.
* Abort state moved off the stack to atomics; the callback can no longer
  reference a destroyed `AbortState`.
* Prompt batch is allocated once per inference and reused across chunks.

### Kotlin

* `activateModel()` performs **load -> warm-up -> self-test** as three distinct,
  reported phases, all off the UI thread. Import commits the new model only if
  all three pass; otherwise the previous model is restored, as before.
* Status strings now distinguish loading, warming up, testing and ready/failure.
* Diagnostics are displayed on the home screen and in the AI panel, and are
  available through `NativeLlama.getDiagnostics()`.
* Database, backup import, class/item actions and Google-related flows are
  untouched. `applicationId` remains `com.flowstate.app.ai`.
* Version bumped to 6 / `2.4-native-ai-diagnostics`.

## How the device-side failure will be verified

Compiling is not evidence of a fix. Verification requires the APK on the Tab S9+:

1. Install the CI artifact (debug build, `applicationIdSuffix .ai`) over the
   previous native build, or clear app data to force bundled-model installation.
2. Capture logs while the app starts: `adb logcat -s FlowStateAI` (run by the
   device owner; I do not use adb/root without permission).
3. Confirm this exact sequence, with real numbers:
   * `Model loaded: arch=gemma3 model_ms=... ctx_ms=... n_ctx=4096 n_batch=512 ...`
   * `Warm-up decode finished in ... ms (result=0)`
   * `SELFTEST:ok=1 format_ms=... tokenize_ms=... prompt_ms=... first_token_ms=... gen_ms=... total_ms=... generated=... abort_reason=0`
   * UI reaches `Gemma 3 1B · Ready offline` only after `SELFTEST:ok=1`.
4. The decisive check is **prompt_ms and gen_ms**, not just `ok`. On this device
   a ~30-token self-test prompt should evaluate in a few seconds and 8 tokens
   should generate in a few seconds. If `prompt_ms` is still near 30 000 ms or
   `abort_reason=2`, the bottleneck is prompt evaluation (try reducing
   `prompt_limit` / `n_ctx`); if `first_token_ms` or `gen_ms` is the large value,
   it is token generation. The diagnostics now make this unambiguous.
5. Send a real chat message and confirm `GENERATE:ok=1 ...` with sensible
   tokens/s, and that a proposed action still requires **Apply** before the Room
   database changes.
6. Restore a JSON backup and confirm item/class counts are unchanged — proves
   user data and Google-derived calendar/class data still work.
7. Import a deliberately corrupt GGUF and confirm the previous model is restored
   and the status reports load failure, not inference failure.

If step 3 still times out, the diagnostics identify the exact stage; the fix is
then a targeted budget/config change rather than another blind guess.
