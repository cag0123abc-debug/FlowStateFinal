# FlowState local inference runtime

This directory contains FlowState's JNI bridge to the pinned `android/llama.cpp` submodule.

- Target ABI: `arm64-v8a` (Samsung Galaxy Tab S9+).
- Inference: on-device CPU, no inference network calls.
- Model: selected/imported by the user after installing the APK; never packaged in the APK.
- Storage: `ModelStorage` copies the GGUF into the app's private files directory.
- Context: bounded to 4K tokens initially to keep memory use predictable.
- Current assistant access: read-only snapshot of the app's `flowstate-v3` localStorage data. It cannot make changes to tasks, notes, or calendar entries yet.

The native library is built from the exact llama.cpp git submodule commit recorded by the FlowState repository. Do not update the submodule pointer without checking Gemma 3 GGUF support and rebuilding the Android APK.
