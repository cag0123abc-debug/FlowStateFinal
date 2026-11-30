# FlowState local inference runtime

This directory contains FlowState's JNI bridge to the pinned `android/llama.cpp` submodule.

- Target ABI: `arm64-v8a` (Samsung Galaxy Tab S9+).
- Inference: on-device CPU, with no network calls for model inference.
- Model: selected/imported by the user after installing the APK; never packaged in the APK.
- Storage: `ModelStorage` copies the GGUF into the app's private files directory and retains the prior model until the new model successfully loads.
- Compatibility: the runtime checks the GGUF architecture and accepts Gemma 3 models; the chat prompt uses Gemma 3 turn markers.
- Context: 4K-token context, prompt decoding in batches of at most 512 tokens.
- Assistant context: a bounded snapshot of current FlowState items, classes, device-local date/time, recent notes, and transcript excerpts.
- Actions: the assistant can propose validated create, update, complete, delete, and supported recurring-item changes. The user must press **Apply change**; deletes have a separate Trash confirmation label. Invalid IDs, fields, dates, categories, or repeat rules are rejected.
- Sync: accepted item changes use FlowState's existing save and Google-sync functions; Google sync remains dependent on the user's existing connection and internet access.

The native library is built from the exact llama.cpp git submodule commit recorded by the FlowState repository. Do not update the submodule pointer without checking Gemma 3 GGUF support and rebuilding the Android APK.
